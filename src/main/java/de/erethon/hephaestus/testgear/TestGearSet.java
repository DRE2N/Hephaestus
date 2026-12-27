package de.erethon.hephaestus.testgear;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The strengths of test equipment, and which items belong to them. */
public enum TestGearSet {
    STARTER("basic", "basic_light", "basic_heavy", null, 1, 0, 0),
    COPPER("copper", "rough", "copper", "copper", 1, 1, 0),
    IRON("iron", "reinforced", "iron", "iron", 10, 8, 0),
    STEEL("steel", "hardened", "steel", "steel", 20, 14, 0),
    BEST("steel", "hardened", "steel", "steel", 20, 20, 5);

    /** Disciplines with these weapons mostly deal magical damage. */
    private static final Set<String> MAGICAL = Set.of("weapon.shield", "weapon.glaive", "weapon.spear", "weapon.seeker");

    private final String weapon;
    private final String light;
    private final String heavy;
    private final String jewellery;
    private final int level;
    private final int orbLevel;
    private final int reinforcement;

    TestGearSet(String weapon, String light, String heavy, String jewellery, int level, int orbLevel, int reinforcement) {
        this.weapon = weapon;
        this.light = light;
        this.heavy = heavy;
        this.jewellery = jewellery;
        this.level = level;
        this.orbLevel = orbLevel;
        this.reinforcement = reinforcement;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public int level() {
        return level;
    }

    public int orbLevel() {
        return orbLevel;
    }

    public int reinforcement() {
        return reinforcement;
    }

    public static TestGearSet byName(String name) {
        for (TestGearSet set : values()) {
            if (set.key().equalsIgnoreCase(name)) {
                return set;
            }
        }
        return null;
    }

    /** @return the weapon for a tag such as weapon.axe */
    public String weapon(String tag) {
        String kind = tag.substring(tag.indexOf('.') + 1);
        return "erethon:" + weapon + "_" + (kind.equals("axe") && this != STARTER ? "battle_axe" : kind);
    }

    /** @return helmet, chestplate, leggings and boots */
    public List<String> armor(Set<String> tags) {
        String material = tags.contains("armor.light") ? light : heavy;
        return List.of("helmet", "chestplate", "leggings", "boots").stream()
                .map(part -> "erethon:" + material + "_" + part).toList();
    }

    /** @return a necklace and two rings, or nothing for starters */
    public List<String> jewellery() {
        if (jewellery == null) {
            return List.of();
        }
        String ring = "erethon:" + jewellery + "_ring";
        return List.of("erethon:" + jewellery + "_necklace", ring, ring);
    }

    /** One socket for each piece, and one more for each metal on weapons, like the recipes. */
    public String weaponSockets() {
        return this == STARTER ? "" : "RGB".substring(0, Math.min(3, level / 10 + 1));
    }

    /** @return the orbs for the sockets, in the same order */
    public static List<String> orbs(String sockets, String weaponTag) {
        boolean magical = MAGICAL.contains(weaponTag);
        List<String> orbs = new ArrayList<>();
        for (char color : sockets.toCharArray()) {
            orbs.add(switch (color) {
                case 'R' -> magical ? "erethon:magic_flame_orb" : "erethon:hammerfall_shard";
                case 'G' -> "erethon:health_crystal";
                default -> "erethon:aegislight_sphere";
            });
        }
        return orbs;
    }
}
