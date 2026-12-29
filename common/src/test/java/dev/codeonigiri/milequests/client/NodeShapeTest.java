package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.data.Quest;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeShapeTest {
    @Test
    void cachedRowsMatchUncachedGeometryAcrossNodeSizes() {
        for (String shape : Quest.SHAPES) {
            for (int size = 12; size <= 72; size++) {
                for (int y = -1; y <= size; y++) {
                    var cached = NodeShape.row(shape, size, y);
                    assertEquals(NodeShape.calculateRow(shape, size, y), cached);
                    assertSame(cached, NodeShape.row(shape, size, y));
                }
            }
        }
    }

    @Test
    void hitTestingMatchesFilledRowsAndTheirInterior() {
        int x = 100;
        int y = 200;
        for (String shape : Quest.SHAPES) {
            for (int size : List.of(12, 23, 24, 72)) {
                assertTrue(NodeShape.contains(shape, x, y, size, x + size / 2.0, y + size / 2.0), shape);
                assertEquals("square".equals(shape), NodeShape.contains(shape, x, y, size, x, y), shape);
                assertFalse(NodeShape.contains(shape, x, y, size, x + size / 2.0, y + size), shape);
                for (int dy = 0; dy < size; dy++) {
                    NodeShape.Row row = NodeShape.row(shape, size, dy);
                    assertTrue(row.left() < row.right(), shape);
                    assertEquals(size, row.left() + row.right(), shape);
                    assertFalse(NodeShape.contains(shape, x, y, size, x + row.left() - 0.01, y + dy));
                    assertTrue(NodeShape.contains(shape, x, y, size, x + row.left(), y + dy));
                    assertTrue(NodeShape.contains(shape, x, y, size, x + row.right() - 0.01, y + dy + 0.99));
                    assertFalse(NodeShape.contains(shape, x, y, size, x + row.right(), y + dy));
                    NodeShape.Row interior = NodeShape.interior(shape, size, dy, row);
                    for (int dx = row.left(); dx < row.right(); dx++) {
                        assertEquals(row.contains(dx - 1) && row.contains(dx + 1)
                                        && NodeShape.row(shape, size, dy - 1).contains(dx)
                                        && NodeShape.row(shape, size, dy + 1).contains(dx),
                                interior.contains(dx), shape);
                    }
                }
            }
        }
    }

    @Test
    void eachShapeHasADistinctSilhouetteAndUnknownShapesUseSquare() {
        int size = 24;
        var silhouettes = new HashSet<List<NodeShape.Row>>();
        for (String shape : Quest.SHAPES) {
            assertTrue(silhouettes.add(IntStream.range(0, size)
                    .mapToObj(y -> NodeShape.row(shape, size, y)).toList()), shape);
        }
        assertEquals(new NodeShape.Row(0, size), NodeShape.row("unknown", size, 0));
        assertEquals(new NodeShape.Row(11, 13), NodeShape.row("diamond", size, 0));
        assertFalse(NodeShape.contains("square", 0, 0, 0, 0, 0));
    }
}
