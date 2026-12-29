package dev.codeonigiri.milequests.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestDragTest {
    @Test
    void zoomedDragMeasuresFromThePressEvenWithoutAnIntermediateDragEvent() {
        TreeViewport viewport = new TreeViewport();
        viewport.zoom(-3, 200, 150);
        QuestView.QuestDrag drag = new QuestView.QuestDrag("new-quest", 200, 150);

        assertFalse(drag.isClick(163, 132));
        assertEquals(0, 2 + drag.gridOffsetX(viewport, 163));
        assertEquals(-3, -2 + drag.gridOffsetY(viewport, 132));
    }

    @Test
    void clickToleranceUsesGuiPixelsRegardlessOfZoom() {
        QuestView.QuestDrag drag = new QuestView.QuestDrag("quest", 200, 150);

        assertTrue(drag.isClick(203, 147));
        assertFalse(drag.isClick(204, 150));
        assertFalse(drag.isClick(200, 146));
    }

    @Test
    void cancellingGesturesClearsBothQuestAndPanState() {
        QuestView.TreeGesture gesture = new QuestView.TreeGesture();
        QuestView.QuestDrag drag = new QuestView.QuestDrag("quest", 192, 96);
        gesture.start(drag);
        assertEquals(drag, gesture.pressed);
        assertFalse(gesture.panning);

        gesture.cancel();
        assertNull(gesture.pressed);
        assertFalse(gesture.panning);

        gesture.start(null);
        assertTrue(gesture.panning);

        gesture.cancel();
        assertNull(gesture.pressed);
        assertFalse(gesture.panning);
    }
}
