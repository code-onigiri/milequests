package dev.codeonigiri.milequests.data;

import java.util.LinkedHashMap;
import java.util.Map;

public record Chapter(String id, Map<String, Object> data, Map<String, Quest> quests) {
    public Chapter(String id, Map<String, Object> data) {
        this(id, data, new LinkedHashMap<>());
    }

    public String title() {
        return Maps.str(data, "title", id);
    }

    public long order() {
        return Maps.num(data, "order", 0);
    }

    public String parent() {
        return Maps.str(data, "parent", "");
    }
}
