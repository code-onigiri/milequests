package dev.codeonigiri.milequests.data;

import java.util.List;
import java.util.Map;

/**
 * A quest, stored exactly as its file describes it. Keys this version does not know are kept, so
 * later features and importers can add their own without this version dropping them on save.
 */
public record Quest(String id, String chapter, Map<String, Object> data) {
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
        for (int i = 0; i < entries.size(); i++) {
            if (Maps.str(entries.get(i), "id").isEmpty()) {
                entries.get(i).put("id", prefix + i);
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

    public List<String> dependencies() {
        return Maps.strings(data, "dependencies");
    }

    public List<Map<String, Object>> tasks() {
        return Maps.maps(data, "tasks");
    }

    public List<Map<String, Object>> rewards() {
        return Maps.maps(data, "rewards");
    }
}
