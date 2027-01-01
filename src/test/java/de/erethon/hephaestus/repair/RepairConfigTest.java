package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.items.Wear;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepairConfigTest {

    private static final YamlConfiguration DEFAULTS = YamlConfiguration.loadConfiguration(new File("src/main/resources/repair.yml"));

    @Test
    void thePriceFollowsLevelRarityAndWear() {
        assertEquals(List.of(), RepairConfig.validate(DEFAULTS));
        RepairConfig config = RepairConfig.load(DEFAULTS);
        assertEquals(12, config.price(20, HRarity.COMMON, 1, false));
        assertEquals(6, config.price(20, HRarity.COMMON, 1, true));
        assertEquals(24, config.price(20, HRarity.EPIC, 1, false));
        assertEquals(6, config.price(20, HRarity.COMMON, 0.5, false));
        assertEquals(1, config.price(0, HRarity.TRASH, 0.001, true));
        assertEquals(0, config.price(20, HRarity.MYTHIC, 0, false));
        assertEquals(4, config.ingots(1));
        assertEquals(1, config.ingots(0.1));
    }

    @Test
    void gearLastsForTheConfiguredHits() {
        double damage = 0;
        for (int hit = 0; hit < 1000; hit++) {
            damage += Wear.perHit(2001, 800, hit % 10 / 10.0);
        }
        assertEquals(2500, damage, 1);
        assertEquals(0, Wear.perHit(201, 1000, 0.5));
        assertEquals(1, Wear.perHit(201, 1000, 0.1));
    }
}
