package de.erethon.hephaestus.refining;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefiningConfigTest {

    private static YamlConfiguration defaults() {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/refining.yml"));
    }

    @Test
    void theDefaultsAreValid() {
        assertEquals(List.of(), RefiningConfig.validate(defaults()));
    }

    @Test
    void everyStepTakesMoreIngots() {
        RefiningConfig config = RefiningConfig.load(defaults());
        assertEquals(1.2, config.factor(5), 1e-9);
        assertEquals(30, config.steps().stream().mapToInt(Integer::intValue).sum());
        assertEquals(2, config.ingots(0));
        assertEquals(0, config.ingots(5));
        assertEquals("erethon:steel_ingot", config.material(29));
        assertNull(config.material(0));
    }

    @Test
    void everyStepCostsMore() {
        YamlConfiguration file = defaults();
        file.set("reinforcing.price", null);
        RefiningConfig config = RefiningConfig.load(file);
        assertEquals(30, config.price(10, 0));
        assertEquals(150, config.price(10, 4));
        assertEquals(0, config.price(10, 5));
    }

    @Test
    void everyStepRaisesTheOrbLimit() {
        YamlConfiguration file = defaults();
        assertEquals(10, RefiningConfig.load(file).orbLimit(10, 0));
        assertEquals(16, RefiningConfig.load(file).orbLimit(10, 3));
        file.set("reinforcing.orbLevelsPerStep", null);
        assertEquals(16, RefiningConfig.load(file).orbLimit(10, 3));
    }

    @Test
    void jobsOnlyReinforceTheirOwnGear() {
        RefiningConfig config = RefiningConfig.load(defaults());
        assertTrue(config.canReinforce("armorsmith", Set.of("equipment.armor", "armor.heavy")));
        assertFalse(config.canReinforce("armorsmith", Set.of("equipment.weapon")));
        assertFalse(config.canReinforce("cook", Set.of("equipment.armor")));
    }

    @Test
    void mergedOrbsStopAtTheHighestLevel() {
        RefiningConfig config = RefiningConfig.load(defaults());
        assertEquals(12, config.mergedLevel(10));
        assertEquals(20, config.mergedLevel(19));
        assertEquals(30, config.mergedLevel(30));
    }

    @Test
    void brokenRulesAreRefused() {
        YamlConfiguration config = defaults();
        config.set("reinforcing.bonusPerStep", 2);
        config.set("reinforcing.steps", List.of(0));
        config.set("orbs.merge.orbs", 1);
        assertEquals(3, RefiningConfig.validate(config).size());
    }
}
