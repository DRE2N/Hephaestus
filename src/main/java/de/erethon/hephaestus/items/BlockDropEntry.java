package de.erethon.hephaestus.items;

import net.minecraft.resources.Identifier;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Set;

public record BlockDropEntry(String itemId, double chance, int minAmount, int maxAmount, Set<String> requiredToolTags) {

    public static void validateDrops(ConfigurationSection config) {
        if (!config.contains("blockDrops")) {
            return;
        }
        ConfigurationSection drops = config.getConfigurationSection("blockDrops");
        if (drops == null) {
            throw new IllegalArgumentException("blockDrops must be a mapping.");
        }
        for (String id : drops.getKeys(false)) {
            ConfigurationSection drop = drops.getConfigurationSection(id);
            if (drop == null) {
                validateItemId(id, id);
                readChance(drops, id, 1, id);
                continue;
            }
            validateItemId(drop.getString("itemId", id), id);
            readChance(drop, "chance", 1, id);
            if ((drop.contains("minAmount") && !drop.isInt("minAmount"))
                    || (drop.contains("maxAmount") && !drop.isInt("maxAmount"))
                    || drop.getInt("minAmount", 1) < 1
                    || drop.getInt("maxAmount", 1) < drop.getInt("minAmount", 1)) {
                throw new IllegalArgumentException(id + " must have whole drop amounts with 1 <= minAmount <= maxAmount.");
            }
            if (drop.contains("requiredToolTags") && (!(drop.get("requiredToolTags") instanceof List<?> tags)
                    || tags.stream().anyMatch(tag -> !(tag instanceof String text) || text.isBlank()))) {
                throw new IllegalArgumentException(id + " requiredToolTags must be a list of non-empty tags.");
            }
        }
    }

    public static double readChance(ConfigurationSection section, String key, double fallback, String label) {
        Object value = section.get(key, fallback);
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() < 0 || number.doubleValue() > 1) {
            throw new IllegalArgumentException(label + " must have a chance between 0 and 1.");
        }
        return number.doubleValue();
    }

    public static void validateItemId(String itemId, String label) {
        if (itemId == null || itemId.isBlank() || Identifier.tryParse(itemId) == null) {
            throw new IllegalArgumentException(label + " must reference a valid item ID.");
        }
    }
}
