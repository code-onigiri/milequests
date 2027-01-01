package dev.codeonigiri.milequests.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;

/**
 * Quests on disk: {@code chapters/<chapter>/chapter.toml} plus one {@code <quest>.toml} per quest
 * beside it. File and directory names are the ids.
 */
public final class QuestStore implements AutoCloseable {
    private static final String CHAPTER_FILE = "chapter.toml";
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path root;
    private final Path chapters;
    private final Path lang;
    private QuestBook book = new QuestBook();
    private List<String> errors = new ArrayList<>();
    private List<FileStamp> fingerprint = List.of();
    private WatchService watcher;
    private Map<Path, WatchKey> watched = Map.of();
    private boolean closed;

    public QuestStore(Path root) {
        this.root = root;
        this.chapters = root.resolve("chapters");
        this.lang = root.resolve("lang");
    }

    public QuestBook book() {
        return book;
    }

    /** Files that could not be loaded. The last good version of each stays in {@link #book}. */
    public List<String> errors() {
        return errors;
    }

    /** Reloads if any file was added, removed or changed. */
    public boolean reloadIfChanged() {
        if (watcher != null && !drainWatchEvents()
                && watched.containsKey(chapters) == Files.isDirectory(chapters)
                && watched.containsKey(lang) == Files.isDirectory(lang)) {
            return false;
        }
        return reloadIfChangedOnDisk();
    }

    /** Checks disk directly for callers that cannot wait for watch events to arrive. */
    public boolean reloadIfChangedOnDisk() {
        prepareWatches();
        List<FileStamp> current = fingerprint();
        if (current.equals(fingerprint)) {
            return false;
        }
        reload(current);
        return true;
    }

    public void reload() {
        prepareWatches();
        reload(fingerprint());
    }

    private boolean drainWatchEvents() {
        boolean dirty = false;
        WatchKey key;
        while ((key = watcher.poll()) != null) {
            boolean events = !key.pollEvents().isEmpty();
            boolean valid = key.reset();
            dirty |= events || !valid;
        }
        return dirty;
    }

    private void prepareWatches() {
        if (closed) {
            return;
        }
        try {
            if (watcher == null) {
                watcher = root.getFileSystem().newWatchService();
            } else {
                drainWatchEvents();
            }
            Map<Path, WatchKey> current = new HashMap<>();
            watch(current, root);
            watch(current, chapters);
            for (Path chapter : list(chapters)) {
                watch(current, chapter);
            }
            watch(current, lang);
            Set<WatchKey> active = new HashSet<>(current.values());
            for (WatchKey key : watched.values()) {
                if (!active.contains(key)) {
                    key.cancel();
                }
            }
            watched = current;
        } catch (IOException | UncheckedIOException | UnsupportedOperationException | SecurityException e) {
            closeWatcher();
        }
    }

    private void watch(Map<Path, WatchKey> current, Path directory) throws IOException {
        if (Files.isDirectory(directory)) {
            current.put(directory, directory.register(watcher, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE));
        }
    }

    @Override
    public void close() {
        closed = true;
        closeWatcher();
    }

    private void closeWatcher() {
        if (watcher != null) {
            try {
                watcher.close();
            } catch (IOException ignored) {
            }
            watcher = null;
            watched = Map.of();
        }
    }

    private void reload(List<FileStamp> current) {
        fingerprint = current;
        List<String> failures = new ArrayList<>();
        List<Chapter> loaded = new ArrayList<>();
        java.util.Set<String> questIds = new java.util.HashSet<>();
        for (Path dir : list(chapters)) {
            String chapterId = dir.getFileName().toString();
            if (!Files.isDirectory(dir)) {
                continue;
            }
            if (!Ids.isValid(chapterId)) {
                failures.add(chapterId + ": ids may only use a-z, 0-9, _ and -");
                continue;
            }
            Map<String, Object> data = read(dir.resolve(CHAPTER_FILE), failures);
            if (data == null) {
                Chapter previous = book.chapters().get(chapterId);
                data = previous != null ? previous.data() : new java.util.LinkedHashMap<>();
            }
            Chapter chapter = new Chapter(chapterId, data);
            for (Path file : list(dir)) {
                String name = file.getFileName().toString();
                if (name.equals(CHAPTER_FILE) || !name.endsWith(".toml")) {
                    continue;
                }
                String id = name.substring(0, name.length() - ".toml".length());
                if (!Ids.isValid(id)) {
                    failures.add(chapterId + "/" + name + ": ids may only use a-z, 0-9, _ and -");
                    continue;
                }
                if (!questIds.add(id)) {
                    failures.add(chapterId + "/" + name + ": another chapter already has a quest with this id");
                    continue;
                }
                Map<String, Object> quest = read(file, failures);
                if (quest != null) {
                    chapter.quests().put(id, Quest.of(id, chapterId, quest));
                } else if (book.quests().get(id) != null) {
                    chapter.quests().put(id, book.quests().get(id));
                }
            }
            loaded.add(chapter);
        }
        book = new QuestBook(loaded, loadTranslations(failures));
        errors = failures;
    }

    private Map<String, Map<String, String>> loadTranslations(List<String> failures) {
        Map<String, Map<String, String>> locales = new LinkedHashMap<>();
        for (Path file : list(lang)) {
            String name = file.getFileName().toString();
            if (!isTranslationFile(file)) {
                continue;
            }
            String locale = name.substring(0, name.length() - ".json".length());
            if (!Ids.isValid(locale)) {
                failures.add("lang/" + name + ": ids may only use a-z, 0-9, _ and -");
                continue;
            }
            try {
                locales.put(locale, readTranslations(file));
            } catch (IOException | IllegalArgumentException | IllegalStateException e) {
                failures.add("lang/" + name + ": " + e.getMessage());
                locales.put(locale, book.translations(locale));
            }
        }
        return locales;
    }

    private static boolean isTranslationFile(Path file) {
        return file.getFileName().toString().endsWith(".json") && !Files.isDirectory(file);
    }

    private static Map<String, String> readTranslations(Path file) throws IOException {
        Map<String, String> values = new TreeMap<>();
        if (!Files.exists(file)) {
            return values;
        }
        try (JsonReader json = new JsonReader(new StringReader(Files.readString(file, StandardCharsets.UTF_8)))) {
            json.beginObject();
            while (json.hasNext()) {
                String key = json.nextName();
                if (json.peek() != JsonToken.STRING) {
                    throw new IllegalStateException("Expected a string for " + key);
                }
                values.put(key, json.nextString());
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalStateException("Unexpected data after the translation object");
            }
        }
        return values;
    }

    private Path translationFile(String locale) {
        requireValid(locale);
        return lang.resolve(locale + ".json");
    }

    private static Map<String, String> editableTranslations(Path file) {
        try {
            return readTranslations(file);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new IllegalArgumentException("Fix the file on disk first: lang/" + file.getFileName() + ": " + e.getMessage());
        }
    }

    public void saveTranslations(String locale, Map<String, String> updates) {
        Path file = translationFile(locale);
        Map<String, String> values = editableTranslations(file);
        updates.forEach((key, value) -> {
            if (value.isEmpty()) {
                values.remove(key);
            } else {
                values.put(key, value);
            }
        });
        write(file, JSON.toJson(values) + "\n");
        reload();
    }

    public record TranslationExport(Path file, int added, int total) {
    }

    public TranslationExport exportTranslations(String locale) {
        Path file = translationFile(locale);
        Map<String, String> values = editableTranslations(file);
        int added = 0;
        for (Map.Entry<String, String> entry : Translations.defaults(book).entrySet()) {
            String current = values.get(entry.getKey());
            if (current == null || (current.isEmpty() && !entry.getValue().isEmpty())) {
                values.put(entry.getKey(), entry.getValue());
                added++;
            }
        }
        write(file, JSON.toJson(values) + "\n");
        reload();
        return new TranslationExport(file, added, values.size());
    }

    public int missingTranslations(String locale) {
        requireValid(locale);
        Map<String, String> values = book.translations(locale);
        return (int) Translations.defaults(book).entrySet().stream()
                .filter(entry -> !entry.getValue().isEmpty() && values.getOrDefault(entry.getKey(), "").isEmpty())
                .count();
    }

    private Map<String, Object> read(Path file, List<String> failures) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return Toml.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            failures.add(chapters.relativize(file) + ": " + e.getMessage());
            return null;
        }
    }

    public void saveChapter(String id, Map<String, Object> data) {
        requireValid(id);
        Map<String, Object> copy = editable(data);
        String parent = Maps.str(copy, "parent");
        if (parent.isBlank()) {
            copy.remove("parent");
        } else {
            requireValid(parent);
            if (!book.chapters().containsKey(parent)) {
                throw new IllegalArgumentException("No such chapter: " + parent);
            }
            if (book.createsChapterCycle(id, parent)) {
                throw new IllegalArgumentException("Chapter parents must not form a loop");
            }
        }
        Path file = chapters.resolve(id).resolve(CHAPTER_FILE);
        requireReadable(file);
        write(file, Toml.write(copy));
        reload();
    }

    public void saveQuest(String chapterId, String id, Map<String, Object> data) {
        requireValid(chapterId);
        requireValid(id);
        if (!book.chapters().containsKey(chapterId)) {
            throw new IllegalArgumentException("No such chapter: " + chapterId);
        }
        Quest existing = book.quests().get(id);
        if (existing != null && !existing.chapter().equals(chapterId)) {
            throw new IllegalArgumentException("Quest " + id + " belongs to chapter " + existing.chapter());
        }
        if (book.createsCycle(id, Maps.strings(data, "dependencies"))) {
            throw new IllegalArgumentException("Dependencies must not form a loop");
        }
        Path file = chapters.resolve(chapterId).resolve(id + ".toml");
        requireReadable(file);
        Map<String, Object> copy = Maps.copy(data);
        copy.remove("id");
        write(file, Toml.write(copy));
        reload();
    }

    /** Rejects a save made from a form that no longer matches the quest; {@code base} is null for a new one. */
    public void requireQuestUnchanged(String id, Object base) {
        Quest quest = book.quests().get(id);
        Object opened = base instanceof Map<?, ?> map ? Quest.of(id, "", Maps.copy(map)).data() : null;
        requireSame(quest == null ? null : quest.data(), opened);
    }

    public void requireChapterUnchanged(String id, Object base) {
        Chapter chapter = book.chapters().get(id);
        requireSame(chapter == null ? null : editable(chapter.data()),
                base instanceof Map<?, ?> map ? editable(map) : null);
    }

    public void requireTranslationsUnchanged(String locale, Object base) {
        if (base instanceof Map<?, ?> opened) {
            Map<String, String> current = book.translations(locale);
            opened.forEach((key, value) -> requireSame(current.getOrDefault(key, ""), value));
        }
    }

    private static void requireSame(Object current, Object opened) {
        if (!Objects.equals(current, opened)) {
            throw new IllegalArgumentException("Changed since you opened it, so nothing was saved. Open it again.");
        }
    }

    private static Map<String, Object> editable(Map<?, ?> chapter) {
        Map<String, Object> copy = Maps.copy(chapter);
        copy.remove("id");
        copy.remove("quests");
        return copy;
    }

    public void deleteQuest(String id) {
        Quest quest = book.quests().get(id);
        if (quest == null) {
            return;
        }
        unlink(Set.of(id));
        delete(file(quest));
        reload();
    }

    public void deleteChapter(String id) {
        Chapter chapter = book.chapters().get(id);
        if (chapter == null) {
            return;
        }
        List<Chapter> children = book.chapters().values().stream()
                .filter(child -> !child.id().equals(id) && child.parent().equals(id))
                .toList();
        children.forEach(child -> requireReadable(chapters.resolve(child.id()).resolve(CHAPTER_FILE)));
        unlink(chapter.quests().keySet());
        for (Chapter child : children) {
            Map<String, Object> data = editable(child.data());
            if (chapter.parent().isBlank()) {
                data.remove("parent");
            } else {
                data.put("parent", chapter.parent());
            }
            write(chapters.resolve(child.id()).resolve(CHAPTER_FILE), Toml.write(data));
        }
        chapter.quests().values().forEach(quest -> delete(file(quest)));
        Path dir = chapters.resolve(id);
        delete(dir.resolve(CHAPTER_FILE));
        if (list(dir).isEmpty()) {
            delete(dir);
        }
        reload();
    }

    /** Removes {@code removed} from the other quests' dependencies, or changes nothing if one cannot be saved. */
    private void unlink(Set<String> removed) {
        List<Quest> dependents = book.quests().values().stream()
                .filter(quest -> !removed.contains(quest.id())
                        && quest.dependenciesView().stream().anyMatch(removed::contains))
                .toList();
        dependents.forEach(quest -> requireReadable(file(quest)));
        for (Quest quest : dependents) {
            List<String> dependencies = quest.dependencies();
            dependencies.removeAll(removed);
            Map<String, Object> data = Maps.copy(quest.data());
            data.put("dependencies", dependencies);
            write(file(quest), Toml.write(data));
        }
    }

    private Path file(Quest quest) {
        return chapters.resolve(quest.chapter()).resolve(quest.id() + ".toml");
    }

    private static void requireValid(String id) {
        if (!Ids.isValid(id)) {
            throw new IllegalArgumentException("Invalid id: " + id);
        }
    }

    /** Saving over a file that failed to parse, such as one with merge conflicts, would lose it. */
    private void requireReadable(Path file) {
        List<String> failures = new ArrayList<>();
        read(file, failures);
        if (!failures.isEmpty()) {
            throw new IllegalArgumentException("Fix the file on disk first: " + failures.get(0));
        }
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            writeAtomically(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void writeAtomically(Path file, String text) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, text, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Path> list(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private List<FileStamp> fingerprint() {
        List<FileStamp> result = new ArrayList<>();
        for (Path dir : list(chapters)) {
            result.add(new FileStamp(dir, 0, null));
            for (Path file : list(dir)) {
                addStamp(result, file, false);
            }
        }
        for (Path file : list(lang)) {
            if (file.getFileName().toString().endsWith(".json")) {
                addStamp(result, file, true);
            }
        }
        return result;
    }

    private static void addStamp(List<FileStamp> result, Path file, boolean skipDirectories) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            if (!skipDirectories || !attributes.isDirectory()) {
                result.add(new FileStamp(file, attributes.size(), attributes.lastModifiedTime()));
            }
        } catch (IOException ignored) {
            result.add(new FileStamp(file, 0, null));
        }
    }

    private record FileStamp(Path path, long size, FileTime modified) {
    }
}
