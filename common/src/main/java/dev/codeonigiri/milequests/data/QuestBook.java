package dev.codeonigiri.milequests.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayDeque;
import java.util.Deque;

/** Every chapter and quest, indexed by id. Quest ids are unique across chapters. */
public final class QuestBook {
    private final Map<String, Chapter> chapters = new LinkedHashMap<>();
    private final Map<String, Quest> quests = new LinkedHashMap<>();

    public QuestBook() {
    }

    public QuestBook(List<Chapter> source) {
        source.stream()
                .sorted(Comparator.comparingLong(Chapter::order).thenComparing(Chapter::id))
                .forEach(chapter -> {
                    chapters.put(chapter.id(), chapter);
                    quests.putAll(chapter.quests());
                });
    }

    public Map<String, Chapter> chapters() {
        return chapters;
    }

    public Map<String, Quest> quests() {
        return quests;
    }

    /** Whether giving {@code quest} these dependencies would make it depend on itself. */
    public boolean createsCycle(String quest, List<String> dependencies) {
        Deque<String> open = new ArrayDeque<>(dependencies);
        Set<String> seen = new HashSet<>();
        while (!open.isEmpty()) {
            String next = open.pop();
            if (next.equals(quest)) {
                return true;
            }
            Quest dependency = quests.get(next);
            if (dependency != null && seen.add(next)) {
                open.addAll(dependency.dependencies());
            }
        }
        return false;
    }

    /** The form sent to clients. */
    public Map<String, Object> toMap() {
        List<Object> list = new ArrayList<>();
        for (Chapter chapter : chapters.values()) {
            Map<String, Object> map = Maps.copy(chapter.data());
            map.put("id", chapter.id());
            List<Object> questList = new ArrayList<>();
            for (Quest quest : chapter.quests().values()) {
                Map<String, Object> questMap = Maps.copy(quest.data());
                questMap.put("id", quest.id());
                questList.add(questMap);
            }
            map.put("quests", questList);
            list.add(map);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("chapters", list);
        return result;
    }

    public static QuestBook fromMap(Map<String, Object> source) {
        List<Chapter> chapters = new ArrayList<>();
        for (Map<String, Object> map : Maps.maps(source, "chapters")) {
            String id = Maps.str(map, "id");
            List<Map<String, Object>> quests = Maps.maps(map, "quests");
            map.remove("id");
            map.remove("quests");
            Chapter chapter = new Chapter(id, map);
            for (Map<String, Object> quest : quests) {
                String questId = Maps.str(quest, "id");
                chapter.quests().put(questId, Quest.of(questId, id, quest));
            }
            chapters.add(chapter);
        }
        return new QuestBook(chapters);
    }
}
