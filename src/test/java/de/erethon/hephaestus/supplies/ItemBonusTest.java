package de.erethon.hephaestus.supplies;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemBonusTest {

    @Test
    void readsKindTimeAndStats() {
        YamlConfiguration item = new YamlConfiguration();
        assertNull(ItemBonus.load(item));
        item.set("bonus.kind", "coating");
        item.set("bonus.minutes", 30);
        item.set("bonus.attributes.advantage_fire", 200);
        assertEquals(new ItemBonus(ItemBonus.Kind.COATING, 30, Map.of("minecraft:advantage_fire", 200.0)), ItemBonus.load(item));
    }

    @Test
    void refusesBrokenBonuses() {
        YamlConfiguration item = new YamlConfiguration();
        item.set("bonus.kind", "soup");
        item.set("bonus.minutes", 0);
        assertEquals(3, ItemBonus.validate(item).size());
        assertNull(ItemBonus.load(item));
        item.set("bonus", null);
        item.set("warSupplies", -1);
        assertTrue(ItemBonus.validate(item).size() == 1);
    }
}
