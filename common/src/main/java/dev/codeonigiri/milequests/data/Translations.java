package dev.codeonigiri.milequests.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Translations {
    public static final String DEFAULT_LOCALE = "en_us";

    private Translations() {
    }

    public static String chapterKey(String id) {
        return "chapter." + id + ".title";
    }

    public static String questKey(String id, String field) {
        return "quest." + id + "." + field;
    }

    public static String entryKey(String quest, String kind, Map<String, Object> entry) {
        return questKey(quest, kind + "." + Maps.str(entry, "id") + ".title");
    }

    static Map<String, String> defaults(QuestBook book) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (Chapter chapter : book.chapters().values()) {
            keys.put(chapterKey(chapter.id()), chapter.title());
            for (Quest quest : chapter.quests().values()) {
                keys.put(questKey(quest.id(), "title"), quest.title());
                keys.put(questKey(quest.id(), "subtitle"), Maps.str(quest.data(), "subtitle"));
                keys.put(questKey(quest.id(), "description"), String.join("\n", Maps.strings(quest.data(), "description")));
                addEntries(keys, quest.id(), "task", quest.tasksView());
                addEntries(keys, quest.id(), "reward", quest.rewardsView());
            }
        }
        return keys;
    }

    private static void addEntries(Map<String, String> keys, String quest, String kind, List<Map<String, Object>> entries) {
        for (Map<String, Object> entry : entries) {
            String title = Maps.str(entry, "title");
            if (!title.isEmpty()) {
                keys.put(entryKey(quest, kind, entry), title);
            }
        }
    }

    public static Map<String, String> strings(Map<?, ?> source) {
        Map<String, String> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key instanceof String name && value instanceof String text) {
                result.put(name, text);
            }
        });
        return result;
    }
}
