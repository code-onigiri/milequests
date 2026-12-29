package dev.codeonigiri.milequests.importer;

import dev.codeonigiri.milequests.data.Ids;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestStore;
import dev.codeonigiri.milequests.data.Toml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ImportBook {
    private final String prefix;
    private final Map<String, ImportedChapter> chapters = new LinkedHashMap<>();
    private final Map<String, ImportedQuest> quests = new LinkedHashMap<>();
    private final Set<String> warnings = new LinkedHashSet<>();

    ImportBook(String prefix) {
        this.prefix = prefix;
    }

    private record Grid(long x, long y) {
    }

    private record ImportedChapter(Map<String, Object> data, Set<Grid> positions, String parent) {
    }

    private record ImportedQuest(String chapter, Map<String, Object> data, List<String> dependencies) {
    }

    boolean chapter(String ref, Map<String, Object> data) {
        return chapter(ref, data, null);
    }

    boolean chapter(String ref, Map<String, Object> data, String parent) {
        if (chapters.putIfAbsent(ref, new ImportedChapter(data, new HashSet<>(), parent)) != null) {
            warn("Chapter " + ref, "duplicate chapter ID; skipped");
            return false;
        }
        return true;
    }

    void quest(String ref, String chapter, Map<String, Object> data, List<String> dependencies, long x, long y) {
        if (quests.putIfAbsent(ref, new ImportedQuest(chapter, data, dependencies)) != null) {
            warn("Quest " + ref, "duplicate quest reference in chapter " + chapter + "; kept the first occurrence");
            return;
        }
        Set<Grid> positions = chapters.get(chapter).positions();
        Grid grid = new Grid(x, y);
        while (!positions.add(grid)) {
            grid = new Grid(grid.x() + 1, y);
        }
        if (grid.x() != x) {
            warn("Quest " + ref, "moved on the grid to avoid overlapping another quest");
        }
        data.put("x", grid.x());
        data.put("y", grid.y());
    }

    void warn(String context, String message) {
        warnings.add(context + ": " + message);
    }

    void ignored(String context, Map<String, Object> source, String... keys) {
        for (String key : keys) {
            Object value = source.get(key);
            if (value != null && !Boolean.FALSE.equals(value)
                    && !(value instanceof Number n && n.doubleValue() == 0)
                    && !(value instanceof List<?> list && list.isEmpty())
                    && !(value instanceof Map<?, ?> map && map.isEmpty())
                    && !(value instanceof String s && (s.isBlank() || s.equals("false") || s.equals("default")))) {
                warn(context, "unsupported setting " + key);
            }
        }
    }

    ImportResult write(Path root) throws IOException {
        Path directory = root.resolve("chapters");
        Set<String> usedChapters = new HashSet<>();
        Set<String> usedQuests = new HashSet<>();
        if (Files.isDirectory(directory)) {
            try (var children = Files.list(directory)) {
                for (Path child : children.toList()) {
                    usedChapters.add(child.getFileName().toString());
                    if (Files.isDirectory(child)) {
                        try (var files = Files.list(child)) {
                            files.map(path -> path.getFileName().toString())
                                    .filter(name -> name.endsWith(".toml"))
                                    .map(name -> name.substring(0, name.length() - 5))
                                    .forEach(usedQuests::add);
                        }
                    }
                }
            }
        }

        Map<String, String> chapterIds = ids(chapters.keySet(), usedChapters, "Chapter");
        Map<String, String> questIds = ids(quests.keySet(), usedQuests, "Quest");
        QuestBook graph = new QuestBook();
        for (var entry : quests.entrySet()) {
            String ref = entry.getKey();
            String id = questIds.get(ref);
            ImportedQuest quest = entry.getValue();
            Set<String> edges = new HashSet<>();
            List<String> dependencies = new ArrayList<>();
            for (String dependency : quest.dependencies()) {
                String target = questIds.get(dependency);
                if (target == null) {
                    warn("Quest " + ref, "missing dependency " + dependency + "; skipped");
                } else if (!edges.add(target)) {
                    warn("Quest " + ref, "duplicate dependency " + dependency + "; skipped");
                } else if (graph.createsCycle(id, List.of(target))) {
                    warn("Quest " + ref, "dependency " + dependency + " would form a cycle; skipped");
                } else {
                    dependencies.add(target);
                }
            }
            quest.data().put("dependencies", dependencies);
            graph.quests().put(id, new Quest(id, chapterIds.get(quest.chapter()), quest.data()));
        }

        List<Path> created = new ArrayList<>();
        try {
            if (!chapters.isEmpty() && !Files.isDirectory(directory)) {
                Files.createDirectories(root);
                Files.createDirectory(directory);
                created.add(directory);
            }
            for (var entry : chapters.entrySet()) {
                Path path = directory.resolve(chapterIds.get(entry.getKey()));
                Files.createDirectory(path);
                created.add(path);
                ImportedChapter chapter = entry.getValue();
                Map<String, Object> data = Maps.copy(chapter.data());
                if (chapter.parent() != null) {
                    data.put("parent", chapterIds.get(chapter.parent()));
                }
                write(path.resolve("chapter.toml"), data, created);
            }
            for (Quest quest : graph.quests().values()) {
                Path path = directory.resolve(quest.chapter()).resolve(quest.id() + ".toml");
                write(path, quest.data(), created);
            }
        } catch (IOException | RuntimeException e) {
            for (int i = created.size() - 1; i >= 0; i--) {
                try {
                    Files.deleteIfExists(created.get(i));
                } catch (IOException | RuntimeException cleanupFailure) {
                    e.addSuppressed(cleanupFailure);
                }
            }
            throw e;
        }
        return new ImportResult(chapters.size(), quests.size(), List.copyOf(warnings));
    }

    private static void write(Path file, Map<String, Object> data, List<Path> created) throws IOException {
        created.add(file.resolveSibling(file.getFileName() + ".tmp"));
        QuestStore.writeAtomically(file, Toml.write(data));
        created.add(file);
    }

    private Map<String, String> ids(Set<String> refs, Set<String> used, String kind) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String ref : refs) {
            String base = prefix + "-" + ref.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
            base = base.substring(0, Math.min(base.length(), 64));
            String id = base;
            for (int n = 2; !used.add(id); n++) {
                String suffix = "-" + n;
                id = base.substring(0, Math.min(base.length(), 64 - suffix.length())) + suffix;
            }
            if (!Ids.isValid(id)) {
                throw new IllegalArgumentException("Invalid generated ID: " + id);
            }
            if (!id.equals(base)) {
                warn(kind + " " + ref, "ID already in use; imported as " + id);
            }
            result.put(ref, id);
        }
        return result;
    }

    static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? Maps.copy(map) : Map.of();
    }

    static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    static String string(Object value) {
        return value instanceof String s ? s : value instanceof Number n ? n.toString() : "";
    }

    static boolean flag(Map<String, Object> data, String key, boolean fallback) {
        Object value = data.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.longValue() != 0;
        }
        String text = string(value);
        return text.equalsIgnoreCase("true") || !text.equalsIgnoreCase("false") && fallback;
    }

    static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put((String) pairs[i], pairs[i + 1]);
        }
        return result;
    }

    static void putText(Map<String, Object> data, String key, String value) {
        if (!value.isBlank()) {
            data.put(key, value);
        }
    }

    static String item(Object value) {
        return value instanceof Map<?, ?> stack ? string(stack.get("id")) : string(value);
    }

    static boolean resource(String value) {
        return value.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_/.-]+");
    }

    static String plain(String text) {
        return text.replaceAll("(?i)§[0-9a-fk-or]", "");
    }

    static List<String> lines(Object value) {
        List<String> result = new ArrayList<>();
        List<?> source = value instanceof List<?> list ? list : List.of(value == null ? "" : value);
        for (Object line : source) {
            if (line instanceof String s) {
                result.addAll(List.of(plain(s).split("\\R", -1)));
            }
        }
        return result.size() == 1 && result.get(0).isEmpty() ? List.of() : result;
    }
}
