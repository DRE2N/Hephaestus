package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.items.HRarity;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The rules from repair.yml.
 *
 * @param death    share of the durability that is lost on death
 * @param amount   ingots for a worn out item
 * @param discount share of the price that ingots save
 */
public record RepairConfig(int weaponHits, int armorHits, double death, double base, double perLevel, Map<HRarity, Double> rarity,
                           int amount, double discount) {

    private static final int WEAPON_HITS = 6000;
    private static final int ARMOR_HITS = 2500;
    private static final double DEATH = 0.1;
    private static final double BASE = 2;
    private static final double PER_LEVEL = 0.5;
    private static final int AMOUNT = 4;
    private static final double DISCOUNT = 0.5;

    public static RepairConfig load(ConfigurationSection config) {
        Map<HRarity, Double> rarity = new EnumMap<>(HRarity.class);
        for (HRarity value : HRarity.values()) {
            rarity.put(value, config.getDouble("price.rarity." + value.name(), 1));
        }
        return new RepairConfig(config.getInt("wear.weaponHits", WEAPON_HITS), config.getInt("wear.armorHits", ARMOR_HITS),
                config.getDouble("wear.death", DEATH), config.getDouble("price.base", BASE), config.getDouble("price.perLevel", PER_LEVEL),
                rarity, config.getInt("material.amount", AMOUNT), config.getDouble("material.discount", DISCOUNT));
    }

    /** @return what is wrong with the file, or an empty list */
    public static List<String> validate(ConfigurationSection config) {
        RepairConfig rules = load(config);
        List<String> problems = new ArrayList<>();
        if (rules.weaponHits < 1 || rules.armorHits < 1) {
            problems.add("Gear must last for at least 1 hit.");
        }
        if (rules.death < 0 || rules.death > 1) {
            problems.add("A death can cost 0 to 1 of the durability.");
        }
        if (rules.base < 0 || rules.perLevel < 0 || rules.rarity.values().stream().anyMatch(factor -> factor < 0)) {
            problems.add("Prices must not be negative.");
        }
        if (rules.amount < 0) {
            problems.add("The ingots for a repair must not be negative.");
        }
        if (rules.discount < 0 || rules.discount > 1) {
            problems.add("Ingots can save 0 to 1 of the price.");
        }
        return problems;
    }

    /**
     * @param worn from 0 for new to 1 for worn out
     * @return the price in herone, at least 1 for anything that is worn at all
     */
    public long price(int level, HRarity itemRarity, double worn, boolean withMaterial) {
        if (worn <= 0) {
            return 0;
        }
        double price = (base + perLevel * level) * rarity.getOrDefault(itemRarity, 1D) * worn * (withMaterial ? 1 - discount : 1);
        // Without the small difference, rounding errors could add a whole coin
        return Math.max(1, (long) Math.ceil(price - 1e-9));
    }

    public int ingots(double worn) {
        return (int) Math.ceil(amount * worn - 1e-9);
    }
}
