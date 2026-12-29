package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChapterLayoutTest {
    @Test
    void visibleNodesKeepDrawOrderAndShapeAwareHoverPicksTheTopHit() {
        Chapter chapter = new Chapter("main", Map.of());
        Quest back = add(chapter, "back", Map.of("shape", "square"));
        Quest front = add(chapter, "front", Map.of("shape", "diamond", "dependencies", List.of("back")));
        add(chapter, "outside", Map.of("x", 10, "size", 2));
        ChapterLayout layout = new ChapterLayout.Cache().get(new QuestBook(List.of(chapter)), chapter);
        List<ChapterLayout.Node> visible = new ArrayList<>();
        layout.visibleNodes(-16, -16, 16, 16, visible);
        assertEquals(List.of(back, front), visible.stream().map(ChapterLayout.Node::quest).toList());
        assertSame(front, ChapterLayout.nodeAt(visible, 0, 0));
        assertSame(back, ChapterLayout.nodeAt(visible, -11, -11));
        assertNull(ChapterLayout.nodeAt(visible, -12.5, -12.5));
        layout.visibleNodes(100, 100, 200, 200, visible);
        assertTrue(visible.isEmpty());
    }

    @Test
    void cachesChapterGeometryAndIgnoresDependenciesWithoutLocalEndpoints() {
        Chapter main = new Chapter("main", Map.of());
        Chapter other = new Chapter("other", Map.of());
        add(main, "start", Map.of("x", -2, "y", 1));
        add(main, "end", Map.of("x", 4, "y", 3, "size", 2,
                "dependencies", List.of("missing", "remote", "start")));
        add(other, "remote", Map.of());
        QuestBook book = new QuestBook(List.of(main, other));
        ChapterLayout.Cache cache = new ChapterLayout.Cache();
        ChapterLayout original = cache.get(book, main);
        assertSame(original, cache.get(book, main));
        assertEquals(32, original.centerX());
        assertEquals(64, original.centerY());
        assertEquals(48, original.nodes().get(1).size());
        assertEquals(List.of("start"), original.edges().stream().map(ChapterLayout.Edge::dependency).toList());
        ChapterLayout.Edge edge = original.edges().get(0);
        assertSame(original.nodes().get(0), edge.from());
        assertSame(original.nodes().get(1), edge.to());
        assertEquals(new GraphEdge.Bounds(-64, 32, 128, 96), edge.bounds());
        assertNotSame(original, cache.get(book, other));
        ChapterLayout switched = cache.get(book, main);
        assertNotSame(switched, cache.get(new QuestBook(List.of(main, other)), main));
    }

    @Test
    void emptyChapterDoesNotRetainNodesEdgesOrCenter() {
        Chapter previous = new Chapter("main", Map.of());
        add(previous, "start", Map.of("x", 3, "y", 4));
        ChapterLayout.Cache cache = new ChapterLayout.Cache();
        cache.get(new QuestBook(List.of(previous)), previous);
        Chapter replacement = new Chapter("main", Map.of());
        ChapterLayout emptied = cache.get(new QuestBook(List.of(replacement)), replacement);
        assertTrue(emptied.nodes().isEmpty());
        assertTrue(emptied.edges().isEmpty());
        assertEquals(0, emptied.centerX());
        assertEquals(0, emptied.centerY());
    }

    private static Quest add(Chapter chapter, String id, Map<String, Object> data) {
        Quest quest = Quest.of(id, chapter.id(), data);
        chapter.quests().put(id, quest);
        return quest;
    }
}
