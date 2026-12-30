package de.erethon.hephaestus.testgear;

import de.erethon.hecate.progression.GearSet;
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
        assertEquals(0, TestGearSet.STARTER.weaponSockets());
        assertEquals(2, TestGearSet.IRON.weaponSockets());
        assertEquals(3, TestGearSet.BEST.weaponSockets());
        assertEquals(List.of("erethon:magic_flame_orb", "erethon:health_crystal", "erethon:aegislight_sphere"),
                RoleOrbs.of(GearSet.BALANCED).weapon().stream().map(orb -> orb.item("weapon.glaive")).toList());
        assertEquals("erethon:hammerfall_shard", RoleOrbs.Orb.DAMAGE.item("weapon.axe"));
    }

    /** A set is a choice, not an upgrade. */
    @Test
    void everySetHasTheSameNumberOfOrbs() {
        for (GearSet set : GearSet.values()) {
            assertEquals(4, RoleOrbs.of(set).armor().size());
            assertEquals(3, RoleOrbs.of(set).weapon().size());
        }
    }
}
