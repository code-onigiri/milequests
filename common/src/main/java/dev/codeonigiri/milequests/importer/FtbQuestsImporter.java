package dev.codeonigiri.milequests.importer;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static dev.codeonigiri.milequests.importer.ImportBook.*;

public final class FtbQuestsImporter {
    private final ImportBook book = new ImportBook("ftb");
    private final Map<String, Map<String, Object>> tables = new LinkedHashMap<>();
    private final Map<String, Object> lang = new HashMap<>();
    private final Set<String> missingTranslations = new HashSet<>();
    private Map<String, Object> teamByType = Map.of();

    private FtbQuestsImporter() {
    }

    public static ImportResult importFrom(Path source, Path root) throws IOException {
        return new FtbQuestsImporter().read(source).write(root);
    }

    private ImportBook read(Path source) throws IOException {
        Path chapterDir = source.resolve("chapters");
        if (!Files.isDirectory(chapterDir)) {
            throw new IOException("FTB Quests chapters directory not found: " + chapterDir);
        }
        loadLanguage(source);
        Map<String, Object> defaults = optional(source.resolve("data.snbt"));
        teamByType = map(defaults.get("default_reward_team_by_type"));
        Map<String, String> groups = new HashMap<>();
        int groupOrder = 0;
        for (Map<String, Object> group : Maps.maps(optional(source.resolve("chapter_groups.snbt")), "chapter_groups")) {
            String rawId = string(group.get("id"));
            if (rawId.isBlank()) {
                continue;
            }
            String id = ref(rawId);
            // Chapter refs are lowercase; output directory IDs are normalized separately.
            String chapterRef = "GROUP-" + id;
            Object title = localized("chapter_group", rawId, "title", group.get("title"));
            long index = Maps.num(group, "order_index", Maps.num(group, "order", groupOrder++));
            if (book.chapter(chapterRef, fields("title", text(title, "Group " + rawId), "order", index))) {
                groups.put(id, chapterRef);
            }
        }
        for (Path file : snbtFiles(source.resolve("reward_tables"))) {
            Map<String, Object> table = readSnbt(file);
            String id = tableRef(table.getOrDefault("id", fileId(file)));
            if (tables.putIfAbsent(id, table) != null) {
                book.warn("Reward table " + id, "duplicate table ID; kept the first table");
            }
        }
        int order = 0;
        for (Path file : snbtFiles(chapterDir)) {
            chapter(readSnbt(file), fileId(file), order++, groups, defaults);
        }
        if (order == 0) {
            book.warn("FTB Quests", "no chapter files found in " + chapterDir);
        }
        return book;
    }

    private void chapter(Map<String, Object> source, String filename, int order, Map<String, String> groups,
            Map<String, Object> defaults) {
        String rawId = string(source.getOrDefault("id", filename));
        String id = ref(rawId);
        Object title = localized("chapter", rawId, "title", source.get("title"));
        long index = Maps.num(source, "order_index", Maps.num(source, "order", order));
        String context = "Chapter " + id;
        Map<String, Object> data = fields("title", text(title, readable(filename, filename)), "order", index);
        icon(data, source, context);
        if (!book.chapter(id, data, groups.get(ref(source.get("group"))))) {
            return;
        }
        book.ignored(context, source, "images", "quest_links", "progression_mode");
        boolean consume = flag(source, "consume_items",
                flag(source, "default_consume_items", flag(defaults, "default_consume_items", false)));
        boolean team = flag(source, "default_reward_team", flag(defaults, "default_reward_team", false));
        boolean matchNbt = flag(source, "default_match_nbt", flag(defaults, "default_match_nbt", false));
        String defaultShape = shapeOr(Maps.str(source, "default_quest_shape"),
                shapeOr(Maps.str(defaults, "default_quest_shape"), Quest.DEFAULT_SHAPE));
        double defaultSize = sizeOr(source, "default_quest_size",
                sizeOr(defaults, "default_quest_size", Quest.DEFAULT_SIZE));
        int next = 0;
        for (Map<String, Object> quest : Maps.maps(source, "quests")) {
            quest(quest, id, ++next, consume, team, matchNbt, defaultShape, defaultSize);
        }
    }

    private void quest(Map<String, Object> source, String chapter, int index,
            boolean consume, boolean team, boolean matchNbt, String defaultShape, double defaultSize) {
        String rawId = string(source.get("id"));
        if (rawId.isBlank()) {
            rawId = chapter + "-quest-" + index;
            book.warn("Chapter " + chapter, "quest without an ID; assigned " + rawId);
        }
        String id = ref(rawId);
        String context = "Quest " + id;
        Map<String, Object> data = fields(
                "description", lines(localized("quest", rawId, "quest_desc", source.get("description"))));
        putText(data, "subtitle", text(localized("quest", rawId, "quest_subtitle",
                source.getOrDefault("subtitle", source.get("quest_subtitle"))), ""));
        icon(data, source, context);
        String shape = shapeOr(Maps.str(source, "shape"), defaultShape);
        if (!Quest.SHAPES.contains(shape)) {
            book.warn(context, "unsupported quest shape " + shape + "; using " + Quest.DEFAULT_SHAPE);
        } else if (!Quest.DEFAULT_SHAPE.equals(shape)) {
            data.put("shape", shape);
        }
        double size = Quest.clampSize(sizeOr(source, "size", defaultSize));
        if (size != Quest.DEFAULT_SIZE) {
            data.put("size", size);
        }
        book.ignored(context, source, "hide", "hide_until_deps_complete", "hide_dependency_lines",
                "dependency_requirement", "min_required_dependencies", "min_required_tasks", "repeatable",
                "progression_mode", "invisible", "optional", "disable_toast", "disable_jei", "hide_text_until_complete",
                "ignore_reward_blocking", "guide_page", "can_repeat");

        List<Map<String, Object>> tasks = new ArrayList<>();
        for (Map<String, Object> task : Maps.maps(source, "tasks")) {
            Map<String, Object> entry = task(task, context, consume, matchNbt);
            if (entry != null) {
                tasks.add(entry);
            }
        }
        if (tasks.isEmpty() && !list(source.get("tasks")).isEmpty()) {
            book.warn(context, "no tasks could be converted; it has no task requirements in milequests");
        }
        List<Map<String, Object>> rewards = new ArrayList<>();
        for (Map<String, Object> reward : Maps.maps(source, "rewards")) {
            Map<String, Object> entry = reward(reward, context, team, false);
            if (entry != null) {
                rewards.add(entry);
            }
        }
        data.put("tasks", tasks);
        data.put("rewards", rewards);
        String fallback = tasks.isEmpty() ? id : Maps.str(tasks.get(0), "title",
                readable(Maps.str(tasks.get(0), "item"), id));
        putText(data, "title", text(localized("quest", rawId, "title", source.get("title")), fallback));
        List<String> dependencies = list(source.get("dependencies")).stream().map(FtbQuestsImporter::ref).toList();
        // A half unit is the usual closest spacing in FTB Quests.
        book.quest(id, chapter, data, dependencies, Math.round(Maps.decimal(source, "x", 0) * 2),
                Math.round(Maps.decimal(source, "y", 0) * 2));
    }

    private static String shapeOr(String shape, String fallback) {
        return shape.isBlank() || "default".equals(shape) ? fallback : shape;
    }

    private static double sizeOr(Map<String, Object> source, String key, double fallback) {
        double size = Maps.decimal(source, key, fallback);
        return Double.isFinite(size) && size > 0 ? size : fallback;
    }

    private Map<String, Object> task(Map<String, Object> source, String quest, boolean consume, boolean matchNbt) {
        String context = quest + " task " + string(source.get("id"));
        String type = type(source);
        Map<String, Object> entry = switch (type) {
            case "checkmark", "checkbox" -> fields("type", "checkbox");
            case "item" -> {
                String item = itemSpec(source.get("item"), context, true,
                        flag(source, "match_nbt", matchNbt) || flag(source, "weak_nbt_match", false));
                book.ignored(context, source, "only_from_crafting", "task_screen_only");
                yield item.isEmpty() ? null : fields("type", "item", "item", item,
                        "count", Math.max(1, Maps.num(source, "count", 1)),
                        "consume", flag(source, "consume_items", consume));
            }
            case "kill" -> target(source, context, "kill", "entity");
            case "stat" -> target(source, context, "stat", "stat");
            case "dimension" -> target(source, context, "dimension", "dimension");
            case "location" -> location(source, context);
            default -> {
                book.warn(context, "unsupported task type " + type);
                yield null;
            }
        };
        if (entry != null) {
            decorate(entry, source, "task", context);
        }
        return entry;
    }

    private Map<String, Object> target(Map<String, Object> source, String context, String type, String key) {
        String value = Maps.str(source, key);
        if (type.equals("kill")) {
            String tag = Maps.str(source, "entityTypeTag");
            if (!tag.isBlank()) {
                value = tag.startsWith("#") ? tag : "#" + tag;
            }
        }
        if (value.isBlank()) {
            book.warn(context, "missing " + key + "; skipped");
            return null;
        }
        Map<String, Object> entry = fields("type", type, key, value);
        if (!type.equals("dimension")) {
            entry.put("count", Math.max(1, Maps.num(source, "value", Maps.num(source, "count", 1))));
        }
        return entry;
    }

    private Map<String, Object> location(Map<String, Object> source, String context) {
        Map<String, Object> entry = target(source, context, "dimension", "dimension");
        if (entry == null) {
            return null;
        }
        entry.put("type", "location");
        List<?> pos = list(source.get("position"));
        List<?> size = list(source.get("size"));
        double radius = Maps.decimal(source, "radius", 1);
        String[] axes = {"x", "y", "z"};
        for (int i = 0; i < axes.length; i++) {
            double coordinate = pos.size() == 3 && pos.get(i) instanceof Number n
                    ? n.doubleValue() : Maps.decimal(source, axes[i], 0);
            if (size.size() == 3 && size.get(i) instanceof Number n) {
                coordinate += (n.doubleValue() - 1) / 2;
                radius = Math.max(radius, n.doubleValue() / 2);
            }
            entry.put(axes[i], coordinate);
        }
        if (!size.isEmpty()) {
            book.warn(context, "rectangular location approximated as a radius");
        }
        book.ignored(context, source, "ignore_dimension");
        entry.put("radius", radius);
        return entry;
    }

    private Map<String, Object> reward(Map<String, Object> source, String quest, boolean team, boolean nested) {
        String context = quest + " reward " + string(source.get("id"));
        String type = type(source);
        Map<String, Object> entry = switch (type) {
            case "item" -> {
                Object stack = source.get("item");
                String item = itemSpec(stack, context, false, true);
                book.ignored(context, source, "random_bonus", "only_one");
                yield item.isEmpty() ? null : fields("type", "item", "item", item, "count",
                        Math.max(1, Maps.num(source, "count", Maps.num(map(stack), "count",
                                Maps.num(map(stack), "Count", 1)))));
            }
            case "xp", "xp_levels" -> fields("type", "xp", "levels", type.equals("xp_levels"),
                    "amount", Maps.num(source, type, Maps.num(source, "amount", 0)));
            case "command" -> {
                String command = Maps.str(source, "command");
                if (command.isBlank()) {
                    book.warn(context, "empty command; skipped");
                    yield null;
                }
                if (!flag(source, "elevate_perms", false)) {
                    book.warn(context, "command runs at milequests reward permission level 2");
                }
                yield fields("type", "command", "command",
                        command.replace("{p}", "{player}").replaceAll("(?<!\\S)@p(?![\\w\\[])", "{player}"));
            }
            case "random", "loot", "choice" -> {
                if (nested) {
                    book.warn(context, "nested " + type + " reward is not supported");
                    yield null;
                }
                yield tableReward(source, context, type);
            }
            default -> {
                book.warn(context, "unsupported reward type " + type);
                yield null;
            }
        };
        if (entry != null) {
            decorate(entry, source, "reward", context);
            if (!nested) {
                boolean defaultTeam = flag(teamByType, "ftbquests:" + type, team);
                entry.put("team", flag(source, "team_reward", defaultTeam));
            } else {
                book.ignored(context, source, "team_reward");
            }
            book.ignored(context, source, "auto", "exclude_from_claim_all", "ignore_reward_blocking");
        }
        return entry;
    }

    private Map<String, Object> tableReward(Map<String, Object> source, String context, String type) {
        String id = tableRef(source.get("table_id"));
        Map<String, Object> table = map(source.get("table_data"));
        String tableContext = context + " inline table";
        if (table.isEmpty()) {
            table = tables.get(id);
            tableContext = "Reward table " + id;
        }
        if (table == null) {
            book.warn(context, "missing reward table " + id + "; skipped");
            return null;
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        int index = 0;
        for (Map<String, Object> item : Maps.maps(table, "rewards")) {
            Map<String, Object> entry = reward(item, tableContext + " entry " + ++index, false, true);
            if (entry != null) {
                double weight = Math.max(0, Maps.decimal(item, "weight", 1));
                if (weight == 0 && !type.equals("choice")) {
                    book.warn(tableContext, "guaranteed zero-weight rewards are not granted by milequests random draws");
                }
                entry.put("weight", weight > 0 ? Math.max(1, Math.round(Math.min(weight, Integer.MAX_VALUE) * 1000)) : 0L);
                entries.add(entry);
            }
        }
        if (entries.isEmpty()) {
            book.warn(context, "reward table " + id + " contains no convertible rewards; skipped");
            return null;
        }
        book.ignored(tableContext, table, "loot_table_id");
        if (type.equals("loot")) {
            book.ignored(tableContext, table, "empty_weight");
        }
        Map<String, Object> entry = fields("type", type.equals("choice") ? "choice" : "random", "entries", entries);
        if (!type.equals("choice")) {
            long rolls = Maps.num(source, "rolls", Maps.num(table, "loot_size", 1));
            entry.put("rolls", Math.min(64, Math.max(1, rolls)));
            if (rolls < 1 || rolls > 64) {
                book.warn(context, "random reward draw count restricted to 1–64");
            }
        }
        return entry;
    }

    private void decorate(Map<String, Object> target, Map<String, Object> source, String kind, String context) {
        putText(target, "title", text(localized(kind, string(source.get("id")), "title", source.get("title")), ""));
        icon(target, source, context);
    }

    private void icon(Map<String, Object> target, Map<String, Object> source, String context) {
        if (source.containsKey("icon") && !"".equals(source.get("icon"))) {
            putText(target, "icon", itemSpec(source.get("icon"), context + " icon", false, true));
        }
    }

    private String itemSpec(Object stack, String context, boolean tags, boolean warnOnData) {
        String item = item(stack);
        Map<String, Object> data = map(stack);
        Map<String, Object> tag = map(data.get("tag"));
        if (item.equals("itemfilters:tag") && tags) {
            String filter = Maps.str(tag, "value", Maps.str(tag, "tag", Maps.str(data, "value")));
            if (filter.isEmpty()) {
                filter = Maps.str(map(data.get("components")), "minecraft:custom_data");
                if (filter.isEmpty()) {
                    Map<String, Object> components = map(data.get("components"));
                    filter = Maps.str(map(components.get("minecraft:custom_data")), "value",
                            Maps.str(components, "itemfilters:tag"));
                }
            }
            item = filter.startsWith("#") ? filter : "#" + filter;
        } else if (warnOnData) {
            book.ignored(context, data, "tag", "components");
        }
        if (!resource(tags && item.startsWith("#") ? item.substring(1) : item) || item.startsWith("itemfilters:")) {
            book.warn(context, "unsupported or missing item " + item + "; skipped");
            return "";
        }
        return item;
    }

    private Object localized(String kind, String id, String key, Object fallback) {
        Object value = lang.get(kind + "." + id + "." + key);
        if (value == null) {
            value = lang.get(kind + "." + id.toUpperCase(Locale.ROOT) + "." + key);
        }
        if (value == null) {
            value = lang.get(kind + "." + id.toLowerCase(Locale.ROOT) + "." + key);
        }
        if (value == null) {
            value = fallback;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::translation).toList();
        }
        return translation(value);
    }

    private Object translation(Object value) {
        if (!(value instanceof String text)) {
            return value;
        }
        if (text.matches("\\{[A-Za-z0-9_.-]+}")) {
            String key = text.substring(1, text.length() - 1);
            if (lang.get(key) instanceof String translated) {
                text = translated;
            } else if (missingTranslations.add(key)) {
                book.warn("FTB Quests", "missing English translation for " + key);
            }
        }
        return text.replaceAll("(?i)&[0-9a-fk-or]", "");
    }

    private void loadLanguage(Path source) throws IOException {
        Path normalized = source.toAbsolutePath().normalize();
        if (normalized.endsWith(Path.of("config", "ftbquests", "quests"))) {
            Path pack = normalized.getParent().getParent().getParent();
            Path language = pack.resolve("kubejs/assets/kubejs/lang/en_us.json");
            if (Files.isRegularFile(language)) {
                try (Reader reader = Files.newBufferedReader(language)) {
                    var json = JsonParser.parseReader(reader);
                    if (json.isJsonObject()) {
                        json.getAsJsonObject().entrySet().forEach(entry -> {
                            if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString()) {
                                lang.put(entry.getKey(), entry.getValue().getAsString());
                            }
                        });
                    }
                } catch (JsonParseException e) {
                    book.warn("FTB Quests", "could not read pack language file " + language + ": " + e.getMessage());
                }
            }
        }
        lang.putAll(optional(source.resolve("lang/en_us.snbt")));
    }

    private static String text(Object value, String fallback) {
        String text = plain(string(value));
        return text.isBlank() ? fallback : text;
    }

    private static String readable(String item, String fallback) {
        String name = item.substring(item.indexOf(':') + 1).replace('_', ' ');
        return name.isEmpty() ? fallback : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String type(Map<String, Object> source) {
        String type = Maps.str(source, "type", "item");
        return type.startsWith("ftbquests:") ? type.substring("ftbquests:".length()) : type;
    }

    private static String ref(Object value) {
        return string(value).toLowerCase(Locale.ROOT);
    }

    private static String tableRef(Object value) {
        if (value instanceof Number n) {
            return String.format("%016x", n.longValue());
        }
        String id = ref(value);
        return id.matches("[a-f0-9]{1,16}") ? "0".repeat(16 - id.length()) + id : id;
    }

    private static String fileId(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - ".snbt".length());
    }

    private static List<Path> snbtFiles(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (var files = Files.list(directory)) {
            return files.filter(Files::isRegularFile).filter(file -> file.toString().endsWith(".snbt")).sorted().toList();
        }
    }

    private static Map<String, Object> optional(Path path) throws IOException {
        return Files.exists(path) ? readSnbt(path) : Map.of();
    }

    private static Map<String, Object> readSnbt(Path path) throws IOException {
        try {
            return SnbtParser.parse(Files.readString(path));
        } catch (IllegalArgumentException e) {
            throw new IOException(path + ": " + e.getMessage(), e);
        }
    }
}
