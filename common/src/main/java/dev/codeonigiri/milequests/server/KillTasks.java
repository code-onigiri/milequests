package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

record KillTasks(Quest quest, List<Map<String, Object>> tasks) {
    static List<KillTasks> index(QuestBook book) {
        List<KillTasks> result = new ArrayList<>();
        for (Quest quest : book.quests().values()) {
            List<Map<String, Object>> tasks = quest.tasksView().stream()
                    .filter(task -> Maps.str(task, "type").equals("kill"))
                    .toList();
            if (!tasks.isEmpty()) {
                result.add(new KillTasks(quest, tasks));
            }
        }
        return List.copyOf(result);
    }
}
