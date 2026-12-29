package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import org.junit.jupiter.api.Test;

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

        List<KillTasks> indexed = KillTasks.index(book(mixed, other, kill));
        assertEquals(List.of(mixed, kill), indexed.stream().map(KillTasks::quest).toList());
        assertEquals(List.of(mixed.tasksView().get(0), mixed.tasksView().get(2)), indexed.get(0).tasks());
        assertSame(kill.tasksView().get(0), indexed.get(1).tasks().get(0));
    }

    @Test
    void skipsEmptyAndNonKillBooksAndDoesNotKeepOldEntries() {
        assertTrue(KillTasks.index(new QuestBook()).isEmpty());
        Quest quest = Quest.of("quest", "chapter", Map.of("tasks", List.of(Map.of("type", "kill"))));
        assertEquals(1, KillTasks.index(book(quest)).size());
        Quest replacement = Quest.of("quest", "chapter",
                Map.of("tasks", List.of(Map.of("type", "checkbox"), Map.of())));
        assertTrue(KillTasks.index(book(replacement)).isEmpty());
    }

    private static QuestBook book(Quest... quests) {
        Chapter chapter = new Chapter("chapter", Map.of());
        for (Quest quest : quests) {
            chapter.quests().put(quest.id(), quest);
        }
        return new QuestBook(List.of(chapter));
    }
}
