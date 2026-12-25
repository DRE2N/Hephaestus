package de.erethon.hephaestus.jobs;

import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HJobTest {

    @Test
    void readsTranslationsWithDottedKeys() throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                translations:
                  name.en: Armorsmith
                  name.de: Rüstungsschmied
                  description.en: Forges armor.
                """);

        assertEquals(Map.of("en", "Armorsmith", "de", "Rüstungsschmied"), HJob.readTranslations(config, "name"));
        assertEquals(Map.of("en", "Forges armor."), HJob.readTranslations(config, "description"));
    }

    @Test
    void aJobOnlyHasAWorkbenchWhenOneIsSet() {
        assertTrue(job(Material.ANVIL).hasCraftingBlock());
        assertFalse(job(null).hasCraftingBlock());
        assertFalse(job(Material.BEDROCK).hasCraftingBlock());
    }

    private static HJob job(Material block) {
        return new HJob("smith", "", 50, null, null, null, block);
    }
}
