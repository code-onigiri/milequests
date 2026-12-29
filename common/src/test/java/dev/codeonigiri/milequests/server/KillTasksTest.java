package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KillTasksTest {
    @Test
    void indexesOnlyKillTasksInBookOrder() {
        Quest mixed = Quest.of("mixed", "chapter", Map.of("tasks", List.of(
                Map.of("type", "kill", "entity", "minecraft:zombie"),
                Map.of("type", "item"),
                Map.of("type", "kill", "entity", "#minecraft:undead"))));
        Quest other = Quest.of("other", "chapter", Map.of("tasks", List.of(Map.of("type", "location"))));
        Quest kill = Quest.of("kill", "chapter", Map.of("tasks", List.of(Map.of("type", "kill"))));

        KillTasks<String> indexed = KillTasks.index(book(mixed, other, kill), spec -> spec);
        List<KillTasks.Task> matching = matching(indexed, "minecraft:zombie", "#minecraft:undead");
        matching.addAll(matching(indexed, "", ""));
        assertEquals(List.of(mixed, mixed, kill), matching.stream().map(KillTasks.Task::quest).toList());
        assertEquals(List.of(mixed.tasksView().get(0), mixed.tasksView().get(2)),
                matching.subList(0, 2).stream().map(KillTasks.Task::data).toList());
        assertSame(kill.tasksView().get(0), matching.get(2).data());
        assertTrue(matching(indexed, "minecraft:creeper", "").isEmpty());
    }

    @Test
    void indexesRemappedEntityIdsUnderTheirCurrentKey() {
        String oldId = "example:old_mob";
        String currentId = "example:mob";
        Quest quest = Quest.of("quest", "chapter", Map.of("tasks", List.of(
                Map.of("type", "kill", "entity", oldId),
                Map.of("type", "kill", "entity", currentId))));

        KillTasks<String> indexed = KillTasks.index(book(quest), spec -> oldId.equals(spec) ? currentId : spec);

        assertEquals(quest.tasksView(), matching(indexed, currentId, "").stream().map(KillTasks.Task::data).toList());
        assertTrue(matching(indexed, oldId, "").isEmpty());
    }

    @Test
    void skipsEmptyAndNonKillBooksAndDoesNotKeepOldEntries() {
        assertTrue(KillTasks.index(new QuestBook(), spec -> spec).isEmpty());
        Quest quest = Quest.of("quest", "chapter", Map.of("tasks", List.of(Map.of("type", "kill"))));
        assertEquals(1, matching(KillTasks.index(book(quest), spec -> spec), "", "").size());
        assertTrue(KillTasks.index(book(quest), spec -> null).isEmpty());
        Quest replacement = Quest.of("quest", "chapter",
                Map.of("tasks", List.of(Map.of("type", "checkbox"), Map.of())));
        assertTrue(KillTasks.index(book(replacement), spec -> spec).isEmpty());
    }

    private static List<KillTasks.Task> matching(KillTasks<String> indexed, String key, String tag) {
        List<KillTasks.Task> result = new ArrayList<>();
        indexed.visitCandidates(key, entry -> (!entry.spec().startsWith("#") || tag.equals(entry.spec()))
                && result.add(entry));
        return result;
    }

    private static QuestBook book(Quest... quests) {
        Chapter chapter = new Chapter("chapter", Map.of());
        for (Quest quest : quests) {
            chapter.quests().put(quest.id(), quest);
        }
        return new QuestBook(List.of(chapter));
    }
}
