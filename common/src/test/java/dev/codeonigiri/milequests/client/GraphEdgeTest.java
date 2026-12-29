package dev.codeonigiri.milequests.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphEdgeTest {
    @Test
    void fillsAxisAlignedEdgesWithOneRectangle() {
        assertEquals(List.of(new Rectangle(1, 2, 8, 4)), rectangles(2, 3, 7, 3));
        assertEquals(List.of(new Rectangle(2, 1, 4, 8)), rectangles(3, 7, 3, 2));
        assertEquals(List.of(new Rectangle(2, 2, 4, 4)), rectangles(3, 3, 3, 3));
    }

    @Test
    void skipsOutsideEdgesAndPreservesVisibleThicknessAtTheBoundary() {
        assertTrue(rectangles(-7, -1, 17, -1).isEmpty());
        assertTrue(rectangles(11, 2, 11, 7).isEmpty());
        assertEquals(List.of(new Rectangle(0, 0, 10, 1)), rectangles(-7, 0, 17, 0));
        assertEquals(List.of(new Rectangle(9, 1, 10, 8)), rectangles(10, 2, 10, 7));
    }

    @Test
    void clipsCrossingEdgesEvenWithBothEndpointsOutside() {
        assertEquals(List.of(new Rectangle(0, 2, 10, 4)), rectangles(-7, 3, 17, 3));
        assertEquals(List.of(new Rectangle(0, 2, 10, 4)),
                rectangles(Integer.MIN_VALUE, 3, Integer.MAX_VALUE, 3));
        var diagonal = rectangles(-5, -1, 15, 9);
        assertEquals(legacyPixels(-5, -1, 15, 9), pixels(diagonal));
        assertTrue(diagonal.size() < 10);
    }

    @Test
    void clipsSnappedStrokesAtBothZoomLimits() {
        TreeViewport viewport = new TreeViewport();
        viewport.zoom(-100, 0, 0);
        int thin = viewport.screenStroke(2);
        assertEquals(List.of(new Rectangle(0, 2, 10, 3)), rectangles(-7, 2.75, 17, 2.75, thin));
        assertTrue(rectangles(-7, 10, 17, 10, thin).isEmpty());

        viewport.zoom(100, 0, 0);
        int thick = viewport.screenStroke(2);
        assertEquals(List.of(new Rectangle(0, 0, 10, 1)), rectangles(-7, -2, 17, -2, thick));
        assertTrue(rectangles(-7, -3, 17, -3, thick).isEmpty());
    }

    @Test
    void batchedSpansMatchClippedOriginalPixelsInEveryDirection() {
        int[] positions = {-7, -1, 0, 3, 7, 10, 15};
        for (int x1 : positions) {
            for (int y1 : positions) {
                for (int x2 : positions) {
                    for (int y2 : positions) {
                        assertEquals(legacyPixels(x1, y1, x2, y2), pixels(rectangles(x1, y1, x2, y2)),
                                x1 + "," + y1 + " to " + x2 + "," + y2);
                    }
                }
            }
        }
    }

    private static List<Rectangle> rectangles(int x1, int y1, int x2, int y2) {
        return rectangles(x1, y1, x2, y2, 2);
    }

    private static List<Rectangle> rectangles(double x1, double y1, double x2, double y2, int stroke) {
        List<Rectangle> result = new ArrayList<>();
        GraphEdge.draw(x1, y1, x2, y2, stroke, 0, 0, 10, 10,
                (left, top, right, bottom) -> result.add(new Rectangle(left, top, right, bottom)));
        return result;
    }

    private static Set<Integer> legacyPixels(int x1, int y1, int x2, int y2) {
        List<Rectangle> stamps = new ArrayList<>();
        int steps = Math.max(1, Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)));
        for (int i = 0; i <= steps; i++) {
            int x = x1 + (x2 - x1) * i / steps;
            int y = y1 + (y2 - y1) * i / steps;
            stamps.add(new Rectangle(Math.max(0, x - 1), Math.max(0, y - 1),
                    Math.min(10, x + 1), Math.min(10, y + 1)));
        }
        return pixels(stamps);
    }

    private static Set<Integer> pixels(List<Rectangle> rectangles) {
        Set<Integer> pixels = new HashSet<>();
        for (Rectangle rectangle : rectangles) {
            for (int x = rectangle.left(); x < rectangle.right(); x++) {
                for (int y = rectangle.top(); y < rectangle.bottom(); y++) {
                    pixels.add(x * 10 + y);
                }
            }
        }
        return pixels;
    }

    private record Rectangle(int left, int top, int right, int bottom) {
    }
}
