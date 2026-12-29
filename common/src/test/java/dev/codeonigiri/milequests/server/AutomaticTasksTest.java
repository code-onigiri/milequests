package dev.codeonigiri.milequests.server;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomaticTasksTest {
    @Test
    void indexesOnlyAutomaticTasksInOrderAndParsesLocation() {
        Chapter chapter = new Chapter("c", Map.of());
        chapter.quests().put("manual", Quest.of("manual", "c", Map.of("tasks", List.of(
                Map.of("type", "kill"), Map.of("type", "checkbox")))));
        chapter.quests().put("auto", Quest.of("auto", "c", Map.of("tasks", List.of(
                Map.of("type", "item", "id", "submit", "consume", true),
                Map.of("type", "item", "id", "collect", "item", "#logs", "count", 5),
                Map.of("type", "location", "id", "near", "dimension", "overworld",
                        "x", -3, "y", 64, "z", 6, "radius", 2.5),
                Map.of("type", "dimension", "id", "same", "dimension", "overworld"),
                Map.of("type", "stat", "id", "jump", "stat", "minecraft:jump", "count", 12),
                Map.of("type", "dimension", "id", "invalid", "dimension", "invalid")))));
        AtomicInteger resolutions = new AtomicInteger();
        var index = AutomaticTasks.index(new QuestBook(List.of(chapter)), id -> {
            resolutions.incrementAndGet();
            return id.equals("invalid") ? null : id;
        });
        assertEquals(List.of("auto"), index.stream().map(entry -> entry.quest().id()).toList());
        var tasks = index.get(0).tasks();
        assertEquals(List.of("auto/collect", "auto/near", "auto/same", "auto/jump", "auto/invalid"),
                tasks.stream().map(AutomaticTasks.Task::key).toList());
        assertEquals(List.of(5L, 1L, 1L, 12L, 1L), tasks.stream().map(AutomaticTasks.Task::required).toList());
        assertEquals("#logs", tasks.get(0).spec());
        assertEquals("overworld", tasks.get(1).dimension());
        assertEquals(-2.5, tasks.get(1).x());
        assertEquals(64, tasks.get(1).y());
        assertEquals(6.5, tasks.get(1).z());
        assertEquals(6.25, tasks.get(1).radiusSquared());
        assertEquals("minecraft:jump", tasks.get(3).spec());
        assertNull(tasks.get(4).dimension());
        assertEquals(2, resolutions.get());
        assertTrue(AutomaticTasks.index(new QuestBook(), id -> id).isEmpty());
    }

    @Test
    void readsEachSlotOnceAndMemoizesExactAndTagCounts() {
        record Stack(String item, int count) {}
        var slots = List.of(new Stack("oak", 2), new Stack("stone", 1), new Stack("oak", 3),
                new Stack(null, 0), new Stack("birch", 4));
        AtomicInteger reads = new AtomicInteger();
        var counts = AutomaticTasks.InventoryCounts.capture(slots.size(), slot -> {
            reads.incrementAndGet();
            return slots.get(slot);
        }, Stack::item, Stack::count);
        AtomicInteger matches = new AtomicInteger();
        assertEquals(5, counts.count("oak", counts::exact));
        assertEquals(0, counts.count("missing", counts::exact));
        assertEquals(9, counts.count("#logs", spec -> counts.matching(item -> {
            matches.incrementAndGet();
            return item.equals("oak") || item.equals("birch");
        })));
        assertEquals(9, counts.count("#logs", spec -> { throw new AssertionError("tag counted twice"); }));
        assertEquals(3, matches.get());
        assertEquals(slots.size(), reads.get());
        var empty = AutomaticTasks.InventoryCounts.capture(0, slots::get, Stack::item, Stack::count);
        assertEquals(0, empty.exact("oak"));
        assertEquals(0, empty.matching(item -> true));
    }
}
