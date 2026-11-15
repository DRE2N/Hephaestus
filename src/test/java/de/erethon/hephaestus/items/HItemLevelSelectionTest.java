package de.erethon.hephaestus.items;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HItemLevelSelectionTest {

    @Test
    void exactRequestedLevelDoesNotFallBackToUnrelatedWeightedLevels() {
        assertEquals(3, HItem.selectRandomLevel(Map.of(1, 10, 20, 10), 3, 3));
    }

    @Test
    void rejectsInvertedLevelBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> HItem.selectRandomLevel(Map.of(1, 10), 5, 4));
    }
}
