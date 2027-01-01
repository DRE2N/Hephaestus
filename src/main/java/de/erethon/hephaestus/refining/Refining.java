package de.erethon.hephaestus.refining;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.tooltip.TooltipCache;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.logging.Level;

/** Loads refining.yml. */
public final class Refining {

    public static final String FILE = "refining.yml";

    private final Hephaestus plugin;
    /** Tooltips are painted on network threads. */
    private volatile RefiningConfig config = RefiningConfig.NONE;

    public Refining(Hephaestus plugin) {
        this.plugin = plugin;
    }

    public RefiningConfig config() {
        return config;
    }

    /** Items for shards that do not exist, so nobody may pay for them. */
    public List<String> missingShards() {
        return config.shards().values().stream().filter(id -> plugin.getLibrary().get(id) == null).sorted().toList();
    }

    /** Keeps the old rules if the file is not valid. */
    public boolean reload() {
        File file = new File(plugin.getDataFolder(), FILE);
        if (!file.exists()) {
            plugin.saveResource(FILE, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not read " + FILE, exception);
            return false;
        }
        List<String> problems = RefiningConfig.validate(yaml);
        if (!problems.isEmpty()) {
            problems.forEach(problem -> plugin.getLogger().severe(FILE + ": " + problem));
            return false;
        }
        config = RefiningConfig.load(yaml);
        TooltipCache.invalidate();
        return true;
    }
}
