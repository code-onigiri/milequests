package dev.codeonigiri.milequests.data;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A quest, stored exactly as its file describes it. Keys this version does not know are kept, so
 * later features and importers can add their own without this version dropping them on save.
 */
public final class Quest {
    public static final String DEFAULT_SHAPE = "square";
    public static final List<String> SHAPES = List.of(
            DEFAULT_SHAPE, "rsquare", "circle", "diamond", "pentagon", "hexagon", "octagon");
    public static final double DEFAULT_SIZE = 1.0;

    /** The entry fields that say what it is, as opposed to how much of it. */
    private static final List<String> IDENTITY = List.of(
            "type", "item", "consume", "entity", "stat", "dimension", "x", "y", "z", "command");

    private final String id;
    private final String chapter;
    private final Map<String, Object> data;
    private final List<String> dependencies;
    private final List<Map<String, Object>> tasks;
    private final List<Map<String, Object>> rewards;

    public Quest(String id, String chapter, Map<String, Object> data) {
        this.id = id;
        this.chapter = chapter;
        this.data = Maps.readOnly(data);
        dependencies = List.copyOf(Maps.strings(this.data, "dependencies"));
        tasks = entryView(this.data.get("tasks"));
        rewards = entryView(this.data.get("rewards"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> entryView(Object value) {
        return value instanceof List<?> list
                ? list.stream().filter(Map.class::isInstance).map(entry -> (Map<String, Object>) entry).toList()
                : List.of();
    }

    public String id() {
        return id;
    }

    public String chapter() {
        return chapter;
    }

    public Map<String, Object> data() {
        return data;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Quest quest && Objects.equals(id, quest.id)
                && Objects.equals(chapter, quest.chapter) && data.equals(quest.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, chapter, data);
    }

    @Override
    public String toString() {
        return "Quest[id=" + id + ", chapter=" + chapter + ", data=" + data + "]";
    }

    public static Quest of(String id, String chapter, Map<String, Object> source) {
        Map<String, Object> data = Maps.copy(source);
        data.remove("id");
        assignIds(data, "tasks", "t");
        assignIds(data, "rewards", "r");
        return new Quest(id, chapter, data);
    }

    private static void assignIds(Map<String, Object> data, String key, String prefix) {
        if (!data.containsKey(key)) {
            return;
        }
        List<Map<String, Object>> entries = Maps.maps(data, key);
        Set<String> used = new HashSet<>();
        entries.forEach(entry -> used.add(Maps.str(entry, "id")));
        for (Map<String, Object> entry : entries) {
            if (Maps.str(entry, "id").isEmpty()) {
                // From what the entry is, not where it is, so that reordering a file keeps progress.
                String base = prefix + Integer.toHexString(
                        IDENTITY.stream().map(entry::get).toList().toString().hashCode());
                String id = base;
                for (int n = 2; !used.add(id); n++) {
                    id = base + "-" + n;
                }
                entry.put("id", id);
            }
        }
        data.put(key, entries);
    }

    public String title() {
        return Maps.str(data, "title");
    }

    public int x() {
        return (int) Maps.num(data, "x", 0);
    }

    public int y() {
        return (int) Maps.num(data, "y", 0);
    }

    public String shape() {
        String shape = Maps.str(data, "shape");
        return SHAPES.contains(shape) ? shape : DEFAULT_SHAPE;
    }

    public double size() {
        return clampSize(Maps.decimal(data, "size", DEFAULT_SIZE));
    }

    public static double clampSize(double size) {
        return Double.isFinite(size) ? Math.max(0.5, Math.min(3.0, size)) : DEFAULT_SIZE;
    }

    public static double sizeInput(String input, double previous) {
        if (input == null) {
            return previous;
        }
        input = input.trim();
        if (input.isEmpty()) {
            return DEFAULT_SIZE;
        }
        try {
            double value = Double.parseDouble(input);
            return Double.isFinite(value) ? clampSize(value) : previous;
        } catch (NumberFormatException ignored) {
            return previous;
        }
    }

    public List<String> dependencies() {
        return Maps.strings(data, "dependencies");
    }

    public List<Map<String, Object>> tasks() {
        return Maps.maps(data, "tasks");
    }

    public List<Map<String, Object>> rewards() {
        return Maps.maps(data, "rewards");
    }

    public List<String> dependenciesView() {
        return dependencies;
    }

    public List<Map<String, Object>> tasksView() {
        return tasks;
    }

    public List<Map<String, Object>> rewardsView() {
        return rewards;
    }
}
