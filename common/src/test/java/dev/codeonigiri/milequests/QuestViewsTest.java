package dev.codeonigiri.milequests;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuestViewsTest {
    @Test
    void reusesDeeplyReadOnlyViewsWithoutChangingDefensiveCopies() {
        var dependencies = new ArrayList<>(List.of("first"));
        Quest quest = Quest.of("quest", "chapter", Map.of(
                "dependencies", dependencies,
                "tasks", List.of(Map.of("type", "checkbox")),
                "rewards", List.of(Map.of("type", "choice", "entries", List.of(Map.of("type", "xp"))))));
        dependencies.clear();
        assertEquals(List.of("first"), quest.dependenciesView());
        assertSame(quest.dependenciesView(), quest.dependenciesView());
        assertSame(quest.tasksView(), quest.tasksView());
        assertSame(quest.rewardsView(), quest.rewardsView());
        assertThrows(UnsupportedOperationException.class, () -> quest.dependenciesView().add("new"));
        assertThrows(UnsupportedOperationException.class, () -> quest.tasksView().clear());
        assertThrows(UnsupportedOperationException.class, () -> quest.tasksView().get(0).put("type", "item"));
        assertThrows(UnsupportedOperationException.class, () -> quest.rewardsView().clear());
        List<?> nested = (List<?>) quest.rewardsView().get(0).get("entries");
        assertThrows(UnsupportedOperationException.class, nested::clear);
        assertThrows(UnsupportedOperationException.class, () -> ((Map<?, ?>) nested.get(0)).clear());

        quest.dependencies().clear();
        quest.tasks().get(0).clear();
        List<?> copiedEntries = (List<?>) quest.rewards().get(0).get("entries");
        ((Map<?, ?>) copiedEntries.get(0)).clear();
        copiedEntries.clear();
        assertEquals(List.of("first"), quest.dependenciesView());
        assertEquals("checkbox", Maps.str(quest.tasksView().get(0), "type"));
        assertEquals(List.of(Map.of("type", "xp")), nested);
    }

    @Test
    void missingAndMalformedListsBehaveLikeDefensiveAccessors() {
        Quest empty = Quest.of("quest", "chapter", Map.of());
        assertEquals(List.of(), empty.dependenciesView());
        assertEquals(List.of(), empty.tasksView());
        assertEquals(List.of(), empty.rewardsView());

        Quest partial = new Quest("quest", "chapter", Map.of(
                "dependencies", List.of("first", 2L),
                "tasks", List.of(false, Map.of("id", "task")),
                "rewards", "invalid"));
        assertEquals(partial.dependencies(), partial.dependenciesView());
        assertEquals(partial.tasks(), partial.tasksView());
        assertEquals(partial.rewards(), partial.rewardsView());
    }
}
