package de.erethon.hephaestus.testgear;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestGearSetTest {

    @Test
    void weaponsFollowTheDiscipline() {
        assertEquals("erethon:steel_battle_axe", TestGearSet.STEEL.weapon("weapon.axe"));
        assertEquals("erethon:basic_axe", TestGearSet.STARTER.weapon("weapon.axe"));
        assertEquals("erethon:iron_shortsword", TestGearSet.IRON.weapon("weapon.shortsword"));
    }

    @Test
    void armorFollowsTheDiscipline() {
        assertEquals("erethon:hardened_helmet", TestGearSet.BEST.armor(Set.of("armor.light")).getFirst());
        assertEquals("erethon:steel_boots", TestGearSet.BEST.armor(Set.of("armor.heavy")).getLast());
        assertEquals("erethon:basic_heavy_chestplate", TestGearSet.STARTER.armor(Set.of("armor.heavy")).get(1));
    }

    @Test
    void betterWeaponsHaveMoreOrbs() {
        assertEquals("", TestGearSet.STARTER.weaponSockets());
        assertEquals("R", TestGearSet.COPPER.weaponSockets());
        assertEquals("RG", TestGearSet.IRON.weaponSockets());
        assertEquals("RGB", TestGearSet.BEST.weaponSockets());
        assertEquals(List.of("erethon:magic_flame_orb", "erethon:health_crystal", "erethon:aegislight_sphere"),
                TestGearSet.orbs("RGB", "weapon.glaive"));
        assertEquals(List.of("erethon:hammerfall_shard"), TestGearSet.orbs("R", "weapon.axe"));
    }
}
