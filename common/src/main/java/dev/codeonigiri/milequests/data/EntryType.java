package dev.codeonigiri.milequests.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The task and reward types and the fields each one has. The editor builds its forms from this, so
 * a new type needs an entry here plus its behaviour on the server.
 */
public record EntryType(String name, List<Field> fields) {
    public enum Kind {
        TEXT, NUMBER, FLAG, ITEM, ENTITY, DIMENSION, STAT,
        /** Fills in a dimension and coordinates from where the player stands. */
        POSITION,
        /** A list of rewards to draw from. */
        REWARDS,
        /** Editor-only kinds for chapter and quest fields. */
        LINES, TASKS, QUEST_REWARDS, SHAPE, DECIMAL, CHAPTER_PARENT
    }

    public record Field(String key, Kind kind, Object initial) {
    }

    public static final Map<String, EntryType> TASKS = types(
            type("checkbox", text("title", "")),
            type("item", item("item", "minecraft:oak_log"), number("count", 1), flag("consume", false)),
            type("kill", new Field("entity", Kind.ENTITY, "minecraft:zombie"), number("count", 1)),
            type("dimension", new Field("dimension", Kind.DIMENSION, "minecraft:the_nether")),
            type("location", new Field("dimension", Kind.DIMENSION, "minecraft:overworld"),
                    number("x", 0), number("y", 64), number("z", 0),
                    number("radius", 8), new Field("position", Kind.POSITION, null)),
            type("stat", new Field("stat", Kind.STAT, "minecraft:jump"), number("count", 10)));

    public static final Map<String, EntryType> REWARDS = types(
            type("item", item("item", "minecraft:bread"), number("count", 1), flag("team", false)),
            type("xp", number("amount", 10), flag("levels", false), flag("team", false)),
            type("command", text("command", "say {player} finished a quest"), text("title", ""), flag("team", false)),
            type("random", number("rolls", 1), rewards(), flag("team", false)),
            type("choice", rewards(), flag("team", false)));

    /** What a random or choice reward may contain. */
    public static final Map<String, EntryType> SUB_REWARDS = types(
            type("item", item("item", "minecraft:bread"), number("count", 1), number("weight", 1)),
            type("xp", number("amount", 10), flag("levels", false), number("weight", 1)),
            type("command", text("command", "say hello {player}"), text("title", ""), number("weight", 1)));

    public Map<String, Object> create() {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", Ids.random());
        entry.put("type", name);
        for (Field field : fields) {
            if (field.kind() == Kind.REWARDS) {
                entry.put(field.key(), new ArrayList<>());
            } else if (field.initial() != null && !"".equals(field.initial())
                    && !Boolean.FALSE.equals(field.initial())) {
                entry.put(field.key(), field.initial());
            }
        }
        return entry;
    }

    private static Field text(String key, String initial) {
        return new Field(key, Kind.TEXT, initial);
    }

    private static Field number(String key, long initial) {
        return new Field(key, Kind.NUMBER, initial);
    }

    private static Field flag(String key, boolean initial) {
        return new Field(key, Kind.FLAG, initial);
    }

    private static Field item(String key, String initial) {
        return new Field(key, Kind.ITEM, initial);
    }

    private static Field rewards() {
        return new Field("entries", Kind.REWARDS, null);
    }

    private static EntryType type(String name, Field... fields) {
        return new EntryType(name, List.of(fields));
    }

    private static Map<String, EntryType> types(EntryType... types) {
        Map<String, EntryType> result = new LinkedHashMap<>();
        for (EntryType type : types) {
            result.put(type.name(), type);
        }
        return result;
    }
}
