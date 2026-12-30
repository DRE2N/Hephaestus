package de.erethon.hephaestus.testgear;

import de.erethon.hecate.progression.GearSet;

import java.util.List;
import java.util.Set;

/**
 * The orbs that make the same equipment good for different things. Jewellery is the same for everyone, because players
 * keep it on in arenas.
 *
 * @param armor  for helmet, chestplate, leggings and boots
 * @param weapon the first ones are used if it has fewer sockets
 */
record RoleOrbs(List<Orb> armor, List<Orb> weapon) {

    static final List<Orb> JEWELLERY = List.of(Orb.DAMAGE, Orb.DAMAGE, Orb.HEALTH);

    /** Disciplines with these weapons mostly deal magical damage. */
    private static final Set<String> MAGICAL = Set.of("weapon.shield", "weapon.glaive", "weapon.spear", "weapon.seeker");

    enum Orb {
        DAMAGE("R", null),
        CRITICAL("R", "erethon:crimson_fang_orb"),
        HEALTH("G", "erethon:health_crystal"),
        HEALING("G", "erethon:heartstone_core"),
        PHYSICAL_GUARD("G", "erethon:plaguesteel_core"),
        MAGICAL_GUARD("G", "erethon:bulwark_core"),
        RESISTANCE("B", "erethon:aegislight_sphere");

        private final String socket;
        private final String item;

        Orb(String socket, String item) {
            this.socket = socket;
            this.item = item;
        }

        /** @return the color of the socket that it needs */
        String socket() {
            return socket;
        }

        String item(String weaponTag) {
            return item != null ? item : MAGICAL.contains(weaponTag) ? "erethon:magic_flame_orb" : "erethon:hammerfall_shard";
        }
    }

    static RoleOrbs of(GearSet set) {
        return switch (set) {
            case BALANCED -> new RoleOrbs(List.of(Orb.DAMAGE, Orb.HEALTH, Orb.RESISTANCE, Orb.HEALTH), List.of(Orb.DAMAGE, Orb.HEALTH, Orb.RESISTANCE));
            case TANK -> new RoleOrbs(List.of(Orb.PHYSICAL_GUARD, Orb.MAGICAL_GUARD, Orb.RESISTANCE, Orb.PHYSICAL_GUARD), List.of(Orb.MAGICAL_GUARD, Orb.RESISTANCE, Orb.DAMAGE));
            case DAMAGE -> new RoleOrbs(List.of(Orb.DAMAGE, Orb.CRITICAL, Orb.RESISTANCE, Orb.CRITICAL), List.of(Orb.DAMAGE, Orb.CRITICAL, Orb.HEALTH));
            case HEALER -> new RoleOrbs(List.of(Orb.HEALING, Orb.HEALING, Orb.RESISTANCE, Orb.HEALING), List.of(Orb.HEALING, Orb.DAMAGE, Orb.RESISTANCE));
        };
    }
}
