package dev.codeonigiri.milequests.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Quests on disk: {@code chapters/<chapter>/chapter.toml} plus one {@code <quest>.toml} per quest
 * beside it. File and directory names are the ids.
 */
public final class QuestStore {
    private static final String CHAPTER_FILE = "chapter.toml";

    private final Path chapters;
    private QuestBook book = new QuestBook();
    private List<String> errors = new ArrayList<>();
    private String fingerprint = "";

    public QuestStore(Path root) {
        this.chapters = root.resolve("chapters");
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
        if (fingerprint().equals(fingerprint)) {
            return false;
        }
        reload();
        return true;
    }

    public void reload() {
        fingerprint = fingerprint();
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
        book = new QuestBook(loaded);
        errors = failures;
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
        Path file = chapters.resolve(id).resolve(CHAPTER_FILE);
        requireReadable(file);
        write(file, Toml.write(editable(data)));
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
        unlink(chapter.quests().keySet());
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
                        && quest.dependencies().stream().anyMatch(removed::contains))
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

    private String fingerprint() {
        StringBuilder result = new StringBuilder();
        for (Path dir : list(chapters)) {
            result.append(dir).append('\n');
            for (Path file : list(dir)) {
                try {
                    result.append(file).append(Files.size(file)).append(Files.getLastModifiedTime(file)).append('\n');
                } catch (IOException e) {
                    result.append(file).append('\n');
                }
            }
        }
        return result.toString();
    }
}
