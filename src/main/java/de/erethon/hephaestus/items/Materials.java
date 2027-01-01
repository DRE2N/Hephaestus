package de.erethon.hephaestus.items;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * The rules from materials.yml.
 *
 * @param replace      vanilla items and the item of ours that takes their place
 * @param unobtainable items that nobody can get, so recipes with them are hidden
 */
public record Materials(Map<String, String> replace, Set<String> unobtainable) {

    public static final String FILE = "materials.yml";

    private static volatile Materials current = new Materials(Map.of(), Set.of());

    public static Materials current() {
        return current;
    }

    /** The item that is really used for an ID from content. Most stay as they are. */
    public static String ours(String itemId) {
        return itemId == null ? null : current.replace.getOrDefault(itemId, itemId);
    }

    public static Materials load(ConfigurationSection config) {
        Map<String, String> replace = new HashMap<>();
        ConfigurationSection section = config.getConfigurationSection("replace");
        if (section != null) {
            for (String vanilla : section.getKeys(false)) {
                String own = section.getString(vanilla);
                if (own != null && !own.isBlank()) {
                    replace.put(vanilla, own);
                }
            }
        }
        return new Materials(Map.copyOf(replace), Set.copyOf(config.getStringList("unobtainable")));
    }

    /** Keeps the old rules if the file cannot be read. */
    public static void reload(Plugin plugin) {
        File file = new File(plugin.getDataFolder(), FILE);
        if (!file.exists()) {
            plugin.saveResource(FILE, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            current = load(yaml);
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not read " + FILE, exception);
        }
    }
}
