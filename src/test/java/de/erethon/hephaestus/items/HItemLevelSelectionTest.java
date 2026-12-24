package de.erethon.hephaestus.items;

import de.erethon.hephaestus.utils.HRandom;
import org.bukkit.configuration.file.YamlConfiguration;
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

    @Test
    void levelsWrittenAsPlainWeightsStayWholeNumbers() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("random:\n  level:\n    '1': 10\n");

        Map<Integer, Integer> weights = HRandom.loadWeights(config, "random.level");

        assertEquals(1, HItem.selectRandomLevel(weights, 1, 20));
    }
}
