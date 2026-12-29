package dev.codeonigiri.milequests.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickerSearchTest {
    @Test
    void matchesLocalizedNamesAndNamespacedIds() {
        String index = PickerSearch.index("minecraft:iron_ingot", "鉄インゴット");
        assertTrue(PickerSearch.matching("鉄").test(index));
        assertTrue(PickerSearch.matching("MINECRAFT:IRON_INGOT").test(index));
        assertTrue(PickerSearch.matching("ingot iron").test(index));
        assertFalse(PickerSearch.matching("iron block").test(index));
    }

    @Test
    void handlesBlankQueriesTagsAndTypedStats() {
        String tag = PickerSearch.index("#c:raw_materials", "#c:raw_materials");
        String stat = PickerSearch.index("minecraft:mined/minecraft:stone", "Blocks Mined: Stone");
        assertTrue(PickerSearch.matching("  ").test(tag));
        assertTrue(PickerSearch.matching("#c:raw materials").test(tag));
        assertTrue(PickerSearch.matching("mined/minecraft:stone").test(stat));
        assertFalse(PickerSearch.matching("minecraft:used/").test(stat));
    }

    @Test
    void selectionCanOnlyBeAcceptedWhileOnTheCurrentPage() {
        assertTrue(PickerSearch.isVisibleResult(5, 3, 3));
        assertFalse(PickerSearch.isVisibleResult(5, 6, 3));
        assertFalse(PickerSearch.isVisibleResult(5, 2, 3));
        assertFalse(PickerSearch.isVisibleResult(-1, 0, 3));
        assertFalse(PickerSearch.isVisibleResult(0, 0, 0));
    }
}
