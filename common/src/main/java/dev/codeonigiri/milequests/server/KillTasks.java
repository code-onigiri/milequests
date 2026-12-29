package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

final class KillTasks<K> {
    record Task(Quest quest, Map<String, Object> data, String spec, int order) {
    }

    private final Map<K, List<Task>> exact = new HashMap<>();
    private final List<Task> tagged = new ArrayList<>();

    static <K> KillTasks<K> index(QuestBook book, Function<String, K> exactKey) {
        KillTasks<K> result = new KillTasks<>();
        int order = 0;
        for (Quest quest : book.quests().values()) {
            for (Map<String, Object> task : quest.tasksView()) {
                if (!Maps.str(task, "type").equals("kill")) {
                    continue;
                }
                String spec = Maps.str(task, "entity");
                Task entry = new Task(quest, task, spec, order++);
                if (spec.startsWith("#")) {
                    result.tagged.add(entry);
                } else {
                    K key = exactKey.apply(spec);
                    if (key != null) {
                        result.exact.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry);
                    }
                }
            }
        }
        return result;
    }

    boolean isEmpty() {
        return exact.isEmpty() && tagged.isEmpty();
    }

    boolean visitCandidates(K key, Predicate<Task> visit) {
        List<Task> matching = exact.getOrDefault(key, List.of());
        boolean changed = false;
        int i = 0;
        int j = 0;
        while (i < matching.size() || j < tagged.size()) {
            if (j == tagged.size() || (i < matching.size() && matching.get(i).order() < tagged.get(j).order())) {
                changed |= visit.test(matching.get(i++));
            } else {
                changed |= visit.test(tagged.get(j++));
            }
        }
        return changed;
    }
}
