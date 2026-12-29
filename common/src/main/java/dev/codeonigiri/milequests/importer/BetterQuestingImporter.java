package dev.codeonigiri.milequests.importer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.codeonigiri.milequests.data.Maps;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static dev.codeonigiri.milequests.importer.ImportBook.*;

public final class BetterQuestingImporter {
    private final ImportBook book = new ImportBook("bq");
    private final Map<String, Map<String, Object>> quests = new LinkedHashMap<>();
    private final Set<String> placed = new HashSet<>();

    private BetterQuestingImporter() {
    }

    public static ImportResult importFrom(Path source, Path root) throws IOException {
        Path file = Files.isDirectory(source) ? source.resolve("DefaultQuests.json") : source;
        return new BetterQuestingImporter().read(file).write(root);
    }

    private ImportBook read(Path file) throws IOException {
        Map<String, Object> source;
        try (Reader reader = Files.newBufferedReader(file)) {
            source = map(decode(JsonParser.parseReader(reader), 0));
        } catch (JsonParseException e) {
            throw new IOException(file + ": " + e.getMessage(), e);
        }
        Object database = source.get("questDatabase");
        Object lines = source.get("questLines");
        if (!collection(database) || !collection(lines)) {
            throw new IOException(file + ": expected BetterQuesting questDatabase and questLines collections");
        }
        entries(database).forEach((index, quest) -> {
            String id = string(quest.getOrDefault("questID", index));
            if (quests.putIfAbsent(id, quest) != null) {
                book.warn("Quest " + id, "duplicate database entry; kept the first definition");
            }
        });
        List<Map.Entry<String, Map<String, Object>>> chapters = new ArrayList<>(entries(lines).entrySet());
        chapters.sort(Comparator.comparingLong(entry -> Maps.num(entry.getValue(), "order", 0)));
        long lastOrder = 0;
        for (var chapter : chapters) {
            String index = chapter.getKey();
            Map<String, Object> line = chapter.getValue();
            long order = Maps.num(line, "order", lastOrder);
            chapter(line, string(line.getOrDefault("lineID", index)), order);
            lastOrder = Math.max(lastOrder, order + 1);
        }
        List<String> unplaced = quests.keySet().stream().filter(id -> !placed.contains(id)).toList();
        if (!unplaced.isEmpty()) {
            String chapter = "unassigned";
            while (!book.chapter(chapter, fields("title", "Unassigned quests", "order", lastOrder))) {
                chapter += "-other";
            }
            book.warn("BetterQuesting", unplaced.size() + " quests outside any quest line were put in Unassigned quests");
            for (int i = 0; i < unplaced.size(); i++) {
                quest(unplaced.get(i), chapter, i % 8, i / 8);
            }
        }
        if (chapters.isEmpty() && quests.isEmpty()) {
            book.warn("BetterQuesting", "no quest lines or quests found in " + file);
        }
        return book;
    }

    private void chapter(Map<String, Object> line, String id, long order) {
        Map<String, Object> source = properties(line);
        String context = "Quest line " + id;
        Map<String, Object> data = fields("title", plain(Maps.str(source, "name", context)), "order", order);
        icon(data, source, context);
        book.ignored(context, source, "bg_image");
        if (!book.chapter(id, data)) {
            return;
        }
        for (Map<String, Object> placement : entries(line.get("quests")).values()) {
            String quest = string(placement.get("id"));
            if (!quests.containsKey(quest)) {
                book.warn(context, "missing quest reference " + quest + "; skipped");
            } else if (!placed.add(quest)) {
                book.warn("Quest " + quest, "also referenced in " + context + "; kept the first placement");
            } else {
                // BQ stores pixel positions; standard BQ nodes are 24px wide.
                quest(quest, id, Math.round(Maps.decimal(placement, "x", 0) / 24),
                        Math.round(Maps.decimal(placement, "y", 0) / 24));
            }
        }
    }

    private void quest(String id, String chapter, long x, long y) {
        Map<String, Object> quest = quests.get(id);
        Map<String, Object> source = properties(quest);
        String context = "Quest " + id;
        Map<String, Object> data = fields("title", plain(Maps.str(source, "name", context)),
                "description", lines(source.get("desc")));
        icon(data, source, context);
        for (String key : List.of("questlogic", "tasklogic")) {
            if (!Maps.str(source, key, "AND").equalsIgnoreCase("AND")) {
                book.warn(context, "unsupported " + key + " " + source.get(key) + "; requires all in milequests");
            }
        }
        String visibility = Maps.str(source, "visibility", "NORMAL");
        if (!visibility.equals("NORMAL") && !visibility.equals("ALWAYS")) {
            book.warn(context, "unsupported visibility " + visibility);
        }
        if (Maps.num(source, "repeattime", -1) >= 0) {
            book.warn(context, "repeatable quests are not supported");
        }
        book.ignored(context, source, "autoclaim", "globalshare", "simultaneous", "issilent");

        List<Map<String, Object>> tasks = new ArrayList<>();
        var taskEntries = entries(quest.get("tasks"));
        taskEntries.values().forEach(task -> task(task, context, tasks));
        if (tasks.isEmpty() && !taskEntries.isEmpty()) {
            book.warn(context, "no tasks could be converted; it has no task requirements in milequests");
        }
        List<Map<String, Object>> rewards = new ArrayList<>();
        boolean team = flag(source, "partysinglereward", flag(source, "partySingleReward", false));
        for (Map<String, Object> reward : entries(quest.get("rewards")).values()) {
            reward(reward, context, team, rewards);
        }
        data.put("tasks", tasks);
        data.put("rewards", rewards);
        List<String> dependencies = list(quest.get("preRequisites")).stream().map(ImportBook::string).toList();
        book.quest(id, chapter, data, dependencies, x, y);
    }

    private void task(Map<String, Object> source, String quest, List<Map<String, Object>> tasks) {
        String context = quest + " task " + string(source.get("index"));
        String type = Maps.str(source, "taskID");
        String title = plain(Maps.str(source, "name", Maps.str(source, "title")));
        List<Map<String, Object>> converted = new ArrayList<>();
        switch (type) {
            case "bq_standard:checkbox" -> converted.add(fields("type", "checkbox"));
            case "bq_standard:retrieval" -> {
                var required = entries(source.get("requiredItems"));
                if (required.isEmpty()) {
                    book.warn(context, "retrieval has no items; skipped");
                }
                book.ignored(context, source, "groupDetect", "autoConsume", "requireOnlyOneItem");
                for (Map<String, Object> stack : required.values()) {
                    Map<String, Object> item = itemEntry(stack, context, !flag(source, "ignoreNBT", false));
                    if (item != null) {
                        item.put("consume", flag(source, "consume", false));
                        converted.add(item);
                    }
                }
            }
            case "bq_standard:hunt" -> {
                String entity = Maps.str(source, "target").toLowerCase(Locale.ROOT);
                if (!resource(entity)) {
                    book.warn(context, "unsupported or missing entity " + entity + "; skipped");
                    break;
                }
                if (!flag(source, "ignoreNBT", false)) {
                    book.ignored(context, source, "targetNBT");
                }
                book.ignored(context, source, "damageType", "subtypes");
                converted.add(fields("type", "kill", "entity", entity, "count",
                        Math.max(1, Maps.num(source, "required", 1))));
            }
            case "bq_standard:location" -> {
                Map<String, Object> location = location(source, context);
                if (location != null) {
                    converted.add(location);
                }
            }
            default -> book.warn(context, "unsupported task type " + type);
        }
        for (Map<String, Object> entry : converted) {
            putText(entry, "title", title);
            tasks.add(entry);
        }
    }

    private Map<String, Object> location(Map<String, Object> source, String context) {
        long dimensionId = Maps.num(source, "dimension", 0);
        String dimension = switch (Long.toString(dimensionId)) {
            case "0" -> "minecraft:overworld";
            case "-1" -> "minecraft:the_nether";
            case "1" -> "minecraft:the_end";
            default -> "";
        };
        if (dimension.isEmpty()) {
            book.warn(context, "unknown legacy dimension " + dimensionId + "; skipped");
            return null;
        }
        if (Maps.num(source, "biome", -1) >= 0) {
            book.warn(context, "unsupported biome restriction");
        }
        book.ignored(context, source, "structure", "visible", "invert", "invertDistance", "taxiCabDist", "hideInfo");
        long range = Maps.num(source, "range", 0);
        if (range <= 0) {
            return fields("type", "dimension", "dimension", dimension);
        }
        return fields("type", "location", "dimension", dimension, "x", Maps.num(source, "posX", 0),
                "y", Maps.num(source, "posY", 0), "z", Maps.num(source, "posZ", 0), "radius", range);
    }

    private void reward(Map<String, Object> source, String quest, boolean team, List<Map<String, Object>> rewards) {
        String context = quest + " reward " + string(source.get("index"));
        String type = Maps.str(source, "rewardID");
        List<Map<String, Object>> converted = new ArrayList<>();
        switch (type) {
            case "bq_standard:item", "bq_standard:choice" -> {
                boolean choice = type.equals("bq_standard:choice");
                var items = entries(source.get(choice ? "choices" : "rewards"));
                List<Map<String, Object>> options = new ArrayList<>();
                for (Map<String, Object> stack : items.values()) {
                    Map<String, Object> item = itemEntry(stack, context, true);
                    if (item != null) {
                        options.add(item);
                    }
                }
                if (options.isEmpty()) {
                    book.warn(context, "no convertible items; skipped");
                } else if (choice) {
                    converted.add(fields("type", "choice", "entries", options));
                } else {
                    converted.addAll(options);
                }
            }
            case "bq_standard:xp" -> converted.add(fields("type", "xp",
                    "amount", Maps.num(source, "amount", 0), "levels", flag(source, "isLevels", false)));
            case "bq_standard:command" -> {
                String command = Maps.str(source, "command").strip();
                if (command.isEmpty() || command.lines().count() > 1) {
                    book.warn(context, "empty or multiline command; skipped");
                    break;
                }
                book.warn(context, "command runs as the claiming player at milequests reward permission level 2");
                String title = Maps.str(source, "title");
                Map<String, Object> entry = fields("type", "command", "command", command.replace("VAR_NAME", "{player}"));
                if (!title.startsWith("bq_standard.")) {
                    putText(entry, "title", plain(title));
                }
                converted.add(entry);
            }
            default -> book.warn(context, "unsupported reward type " + type);
        }
        for (Map<String, Object> entry : converted) {
            entry.put("team", team);
            rewards.add(entry);
        }
    }

    private void icon(Map<String, Object> target, Map<String, Object> source, String context) {
        if (source.containsKey("icon")) {
            Map<String, Object> stack = map(source.get("icon"));
            String item = item(stack);
            if (resource(item)) {
                target.put("icon", item);
                book.ignored(context + " icon " + item, stack, "Damage", "tag");
            } else {
                book.warn(context, "unsupported or missing icon " + item);
            }
        }
    }

    private Map<String, Object> itemEntry(Map<String, Object> stack, String context, boolean warnOnNbt) {
        String item = item(stack);
        if (!resource(item) || item.equals("minecraft:air") || item.equals("bq_standard:loot_chest")) {
            book.warn(context, "unsupported or missing item " + item + "; skipped");
            return null;
        }
        if (warnOnNbt) {
            book.ignored(context + " item " + item, stack, "tag");
        }
        book.ignored(context + " item " + item, stack, "Damage", "OreDict");
        return fields("type", "item", "item", item, "count", Math.max(1, Maps.num(stack, "Count", 1)));
    }

    private static Map<String, Object> properties(Map<String, Object> source) {
        Map<String, Object> properties = map(source.get("properties"));
        return map(properties.get("betterquesting"));
    }

    private static boolean collection(Object value) {
        return value instanceof List<?> || value instanceof Map<?, ?>;
    }

    private static Map<String, Map<String, Object>> entries(Object value) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) instanceof Map<?, ?> entry) {
                    result.put(Integer.toString(i), Maps.copy(entry));
                }
            }
        } else if (value instanceof Map<?, ?> map) {
            map.forEach((key, entry) -> {
                if (entry instanceof Map<?, ?> object) {
                    result.put(key.toString(), Maps.copy(object));
                }
            });
        }
        return result;
    }

    private static Object decode(JsonElement node, int depth) {
        if (depth > 128) {
            throw new JsonParseException("BetterQuesting JSON nesting is too deep");
        }
        if (node.isJsonObject()) {
            Map<String, Object> result = new LinkedHashMap<>();
            node.getAsJsonObject().entrySet().forEach(entry -> result.put(
                    entry.getKey().replaceFirst(":(?:[0-9]|1[0-2])$", ""), decode(entry.getValue(), depth + 1)));
            return result;
        }
        if (node.isJsonArray()) {
            List<Object> result = new ArrayList<>();
            node.getAsJsonArray().forEach(element -> result.add(decode(element, depth + 1)));
            return result;
        }
        if (node.isJsonPrimitive()) {
            var value = node.getAsJsonPrimitive();
            if (value.isBoolean()) {
                return value.getAsBoolean();
            }
            return value.isNumber() ? value.getAsNumber() : value.getAsString();
        }
        return null;
    }
}
