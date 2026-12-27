package de.erethon.hephaestus.supplies;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Stats that a player has for a while after using an item. One of each kind works at a time. */
public record ItemBonus(Kind kind, int minutes, Map<String, Double> attributes) {

    public static final int MOST_MINUTES = 240;

    public enum Kind {
        FOOD, POTION, COATING;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** @return the bonus of an item file, or null if it has none or a broken one */
    public static ItemBonus load(ConfigurationSection item) {
        ConfigurationSection section = item.getConfigurationSection("bonus");
        if (section == null || !validate(item).isEmpty()) {
            return null;
        }
        Map<String, Double> attributes = new TreeMap<>();
        ConfigurationSection values = section.getConfigurationSection("attributes");
        for (String key : values.getKeys(false)) {
            attributes.put(key.contains(":") ? key : "minecraft:" + key, values.getDouble(key));
        }
        return new ItemBonus(kind(section.getString("kind")), section.getInt("minutes"), attributes);
    }

    public static List<String> validate(ConfigurationSection item) {
        List<String> problems = new ArrayList<>();
        if (item.getInt("warSupplies") < 0) {
            problems.add("War supplies must not be negative.");
        }
        if (!item.contains("bonus")) {
            return problems;
        }
        ConfigurationSection section = item.getConfigurationSection("bonus");
        if (section == null) {
            return List.of("The bonus needs a kind, minutes and stats.");
        }
        if (kind(section.getString("kind")) == null) {
            problems.add("The bonus must be food, potion or coating.");
        }
        if (section.getInt("minutes") < 1 || section.getInt("minutes") > MOST_MINUTES) {
            problems.add("The bonus must last from 1 to " + MOST_MINUTES + " minutes.");
        }
        ConfigurationSection attributes = section.getConfigurationSection("attributes");
        if (attributes == null || attributes.getKeys(false).isEmpty()) {
            problems.add("The bonus needs at least one stat.");
        } else {
            for (String key : attributes.getKeys(false)) {
                if (!(attributes.get(key) instanceof Number)) {
                    problems.add("The bonus for " + key + " must be a number.");
                }
            }
        }
        return problems;
    }

    private static Kind kind(String name) {
        for (Kind kind : Kind.values()) {
            if (kind.key().equalsIgnoreCase(name)) {
                return kind;
            }
        }
        return null;
    }
}
