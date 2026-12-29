package dev.codeonigiri.milequests.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreeViewportTest {
    private static final double EPSILON = 1e-9;

    @Test
    void zoomKeepsWorldPointUnderThePointerEvenAtLimits() {
        TreeViewport viewport = new TreeViewport();
        viewport.pan(110.5, -21);
        double x = 193;
        double y = 95.5;
        double worldX = viewport.worldX(x);
        double worldY = viewport.worldY(y);

        viewport.zoom(1, x, y);
        assertEquals(1.2, viewport.scale(), EPSILON);
        assertEquals(worldX, viewport.worldX(x), EPSILON);
        assertEquals(worldY, viewport.worldY(y), EPSILON);

        viewport.zoom(100, x, y);
        assertEquals(3, viewport.scale());
        assertEquals(worldX, viewport.worldX(x), EPSILON);
        assertEquals(worldY, viewport.worldY(y), EPSILON);

        viewport.zoom(-100, x, y);
        assertEquals(0.25, viewport.scale());
        assertEquals(worldX, viewport.worldX(x), EPSILON);
        assertEquals(worldY, viewport.worldY(y), EPSILON);
    }

    @Test
    void resetKeepsTheCanvasCenterAndRestoresOriginalScale() {
        TreeViewport viewport = new TreeViewport();
        viewport.zoom(3, 150, 60);
        viewport.center(-64, 96, 200, 100);
        viewport.resetZoom(200, 100);

        assertEquals(1, viewport.scale());
        assertEquals(264, viewport.offsetX(), EPSILON);
        assertEquals(4, viewport.offsetY(), EPSILON);
    }

    @Test
    void dependencyStrokeNeverBecomesSubpixel() {
        TreeViewport viewport = new TreeViewport();
        assertEquals(2, viewport.screenStroke(2));

        viewport.zoom(-100, 200, 100);
        viewport.center(64, -32, 200, 100);
        assertEquals(200, viewport.screenX(64), EPSILON);
        assertEquals(208, viewport.screenX(96), EPSILON);
        assertEquals(100, viewport.screenY(-32), EPSILON);
        assertEquals(1, viewport.screenStroke(2));

        viewport.zoom(100, 200, 100);
        assertEquals(6, viewport.screenStroke(2));
    }

    @Test
    void panningAndHitTestingUseTheSameCoordinatesAtBothZoomLimits() {
        TreeViewport viewport = new TreeViewport();
        for (double steps : new double[]{100, -100}) {
            viewport.zoom(steps, 0, 0);
            viewport.center(64, -32, 200, 100);
            viewport.pan(20, -15);
            assertEquals(64, viewport.worldX(220), EPSILON);
            assertEquals(-32, viewport.worldY(85), EPSILON);
            assertTrue(NodeShape.contains("diamond", 52, -44, 24,
                    viewport.worldX(220), viewport.worldY(85)));
            assertFalse(NodeShape.contains("diamond", 52, -44, 24,
                    viewport.worldX(220 - 11 * viewport.scale()),
                    viewport.worldY(85 - 11 * viewport.scale())));
            assertEquals(32, viewport.worldDelta(32 * viewport.scale()), EPSILON);
        }
    }
}
