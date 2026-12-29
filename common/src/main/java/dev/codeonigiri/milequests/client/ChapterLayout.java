package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

record ChapterLayout(List<ChapterLayout.Node> nodes, List<ChapterLayout.Edge> edges, double centerX, double centerY) {
    static final int GRID = 32;
    static final int NODE = 24;

    record Node(Quest quest, int centerX, int centerY, int size, String shape, int x, int y, int right, int bottom) {
        Node(Quest quest, int centerX, int centerY, int size) {
            this(quest, centerX, centerY, size, quest.shape(), centerX - size / 2, centerY - size / 2,
                    centerX - size / 2 + size, centerY - size / 2 + size);
        }

        boolean visible(double left, double top, double right, double bottom) {
            return this.right > left && x < right && this.bottom > top && y - 2 < bottom;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < right && my >= y && my < bottom && NodeShape.contains(shape, x, y, size, mx, my);
        }
    }

    record Edge(String dependency, Node from, Node to, GraphEdge.Bounds bounds) {
        Edge(String dependency, Node from, Node to) {
            this(dependency, from, to, GraphEdge.Bounds.between(from.centerX(), from.centerY(), to.centerX(), to.centerY()));
        }
    }

    private static ChapterLayout build(Chapter chapter) {
        if (chapter.quests().isEmpty()) {
            return new ChapterLayout(List.of(), List.of(), 0, 0);
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        List<Node> nodes = new ArrayList<>(chapter.quests().size());
        Map<String, Node> byId = new HashMap<>();
        for (var entry : chapter.quests().entrySet()) {
            Quest quest = entry.getValue();
            int x = quest.x();
            int y = quest.y();
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            Node node = new Node(quest, x * GRID, y * GRID, Math.max(12, (int) Math.round(NODE * quest.size())));
            nodes.add(node);
            byId.put(entry.getKey(), node);
        }
        List<Edge> edges = new ArrayList<>();
        for (Node to : nodes) {
            for (String dependency : to.quest().dependenciesView()) {
                Node from = byId.get(dependency);
                if (from != null) {
                    edges.add(new Edge(dependency, from, to));
                }
            }
        }
        return new ChapterLayout(List.copyOf(nodes), List.copyOf(edges),
                ((double) minX + maxX) * GRID / 2, ((double) minY + maxY) * GRID / 2);
    }

    void visibleNodes(double left, double top, double right, double bottom, List<Node> result) {
        result.clear();
        for (Node node : nodes) {
            if (node.visible(left, top, right, bottom)) {
                result.add(node);
            }
        }
    }

    static Quest nodeAt(List<Node> candidates, double x, double y) {
        for (int i = candidates.size() - 1; i >= 0; i--) {
            Node node = candidates.get(i);
            if (node.contains(x, y)) {
                return node.quest();
            }
        }
        return null;
    }

    static final class Cache {
        private QuestBook book;
        private Chapter chapter;
        private ChapterLayout layout;

        ChapterLayout get(QuestBook currentBook, Chapter currentChapter) {
            if (book != currentBook || chapter != currentChapter) {
                layout = build(currentChapter);
                book = currentBook;
                chapter = currentChapter;
            }
            return layout;
        }
    }
}
