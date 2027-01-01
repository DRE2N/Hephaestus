package de.erethon.hephaestus.refining;

import de.erethon.hephaestus.items.orbs.OrbColor;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** The rules from refining.yml. */
public record RefiningConfig(String block, double bonusPerStep, int orbLevelsPerStep, List<Integer> steps, int experience, Map<String, Set<String>> jobs,
                             TreeMap<Integer, String> materials, String orbJob, Map<OrbColor, String> shards,
                             Merge merge, Reroll reroll, Price price) {

    public static final int MOST_STEPS = 10;
    private static final String DEFAULT_BLOCK = "minecraft:smithing_table";
    private static final int DEFAULT_ORB_LEVELS = 2;
    private static final int MOST_ORB_LEVELS = 10;
    private static final double DEFAULT_PRICE = 10;
    private static final double DEFAULT_PRICE_PER_LEVEL = 2;
    static final RefiningConfig NONE = new RefiningConfig("", 0, 0, List.of(), 0, Map.of(), new TreeMap<>(), "", Map.of(),
            new Merge(3, 0, 0, 0, 0), new Reroll(0, 0), new Price(0, 0));

    public record Merge(int orbs, int shards, int levels, int maxLevel, int experience) {
    }

    public record Reroll(int shards, int experience) {
    }

    /** In herone for the first step. The second costs twice as much, and so on. */
    public record Price(double base, double perLevel) {
    }

    public static RefiningConfig load(ConfigurationSection config) {
        Map<String, Set<String>> jobs = new HashMap<>();
        for (String job : keys(config, "reinforcing.jobs")) {
            jobs.put(job, Set.copyOf(config.getStringList("reinforcing.jobs." + job)));
        }
        TreeMap<Integer, String> materials = new TreeMap<>();
        for (String level : keys(config, "reinforcing.materials")) {
            materials.put(Integer.parseInt(level), config.getString("reinforcing.materials." + level));
        }
        Map<OrbColor, String> shards = new EnumMap<>(OrbColor.class);
        for (String color : keys(config, "orbs.shards")) {
            shards.put(OrbColor.fromString(color), config.getString("orbs.shards." + color));
        }
        return new RefiningConfig(config.getString("block", DEFAULT_BLOCK), config.getDouble("reinforcing.bonusPerStep"),
                config.getInt("reinforcing.orbLevelsPerStep", DEFAULT_ORB_LEVELS), List.copyOf(config.getIntegerList("reinforcing.steps")),
                config.getInt("reinforcing.experience"), jobs, materials, config.getString("orbs.job", ""), shards,
                new Merge(config.getInt("orbs.merge.orbs", 3), config.getInt("orbs.merge.shards"), config.getInt("orbs.merge.levels", 2),
                        config.getInt("orbs.merge.maxLevel", 20), config.getInt("orbs.merge.experience")),
                new Reroll(config.getInt("orbs.reroll.shards"), config.getInt("orbs.reroll.experience")),
                new Price(config.getDouble("reinforcing.price.base", DEFAULT_PRICE), config.getDouble("reinforcing.price.perLevel", DEFAULT_PRICE_PER_LEVEL)));
    }

    private static Set<String> keys(ConfigurationSection config, String path) {
        ConfigurationSection section = config.getConfigurationSection(path);
        return section == null ? Set.of() : section.getKeys(false);
    }

    /** @return what is wrong with the file, or an empty list */
    public static List<String> validate(ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        if (!config.getString("block", DEFAULT_BLOCK).matches("minecraft:[a-z0-9_]+")) {
            problems.add("Choose the block that opens the reinforcing window.");
        }
        double bonus = config.getDouble("reinforcing.bonusPerStep");
        if (bonus <= 0 || bonus > 0.25) {
            problems.add("Each step of reinforcing must give more than 0 % and at most 25 %.");
        }
        int orbLevels = config.getInt("reinforcing.orbLevelsPerStep", DEFAULT_ORB_LEVELS);
        if (orbLevels < 0 || orbLevels > MOST_ORB_LEVELS) {
            problems.add("Each step of reinforcing can raise the orb limit by 0 to " + MOST_ORB_LEVELS + " levels.");
        }
        List<Integer> steps = config.getIntegerList("reinforcing.steps");
        if (steps.isEmpty() || steps.size() > MOST_STEPS || steps.stream().anyMatch(ingots -> ingots < 1 || ingots > 256)) {
            problems.add("Reinforcing needs 1 to " + MOST_STEPS + " steps with 1 to 256 ingots each.");
        }
        for (String job : keys(config, "reinforcing.jobs")) {
            if (config.getStringList("reinforcing.jobs." + job).isEmpty()) {
                problems.add("The job " + job + " needs at least one tag of items it can reinforce.");
            }
        }
        if (keys(config, "reinforcing.materials").isEmpty()) {
            problems.add("Reinforcing needs a material.");
        }
        for (String level : keys(config, "reinforcing.materials")) {
            if (!level.matches("\\d{1,3}")) {
                problems.add("The level of a material must be a number: " + level);
            }
            if (blank(config.getString("reinforcing.materials." + level))) {
                problems.add("The material from level " + level + " needs an item.");
            }
        }
        if (blank(config.getString("orbs.job"))) {
            problems.add("Choose the job that works with orbs.");
        }
        for (String color : keys(config, "orbs.shards")) {
            if (OrbColor.fromString(color) == null || blank(config.getString("orbs.shards." + color))) {
                problems.add("The shards for " + color + " need a known color and an item.");
            }
        }
        if (config.getInt("orbs.merge.orbs") < 2 || config.getInt("orbs.merge.orbs") > 64) {
            problems.add("Merging needs 2 to 64 orbs.");
        }
        if (config.getInt("orbs.merge.levels") < 1) {
            problems.add("A merged orb must be at least one level higher.");
        }
        if (config.getInt("orbs.merge.maxLevel") < 1) {
            problems.add("The highest level of merged orbs must be at least 1.");
        }
        for (String path : List.of("reinforcing.experience", "orbs.merge.shards", "orbs.merge.experience", "orbs.reroll.shards", "orbs.reroll.experience",
                "reinforcing.price.base", "reinforcing.price.perLevel")) {
            if (config.getDouble(path) < 0) {
                problems.add(path + " must not be negative.");
            }
        }
        return problems;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    /** What the base stats of an item are multiplied with. */
    public double factor(int reinforcement) {
        return 1 + bonusPerStep * reinforcement;
    }

    /** The highest level of orbs that fit into an item. */
    public int orbLimit(int itemLevel, int reinforcement) {
        return itemLevel + orbLevelsPerStep * reinforcement;
    }

    /** The ingots for the next step, or 0 if there is none. */
    public int ingots(int reinforcement) {
        return reinforcement < 0 || reinforcement >= steps.size() ? 0 : steps.get(reinforcement);
    }

    /** What the next step costs in herone, or 0 if there is none. */
    public long price(int itemLevel, int reinforcement) {
        return ingots(reinforcement) == 0 ? 0 : Math.round((price.base() + price.perLevel() * itemLevel) * (reinforcement + 1));
    }

    /** The item that reinforces gear of this level, or null. */
    public String material(int itemLevel) {
        Map.Entry<Integer, String> material = materials.floorEntry(itemLevel);
        return material == null ? null : material.getValue();
    }

    public boolean canReinforce(String job, Set<String> tags) {
        return !Collections.disjoint(jobs.getOrDefault(job, Set.of()), tags);
    }

    /** Every job that has something to do at the block. */
    public Set<String> workers() {
        Set<String> workers = new TreeSet<>(jobs.keySet());
        workers.add(orbJob);
        return workers;
    }

    /** The level of an orb after merging. */
    public int mergedLevel(int level) {
        return Math.max(level, Math.min(level + merge.levels(), merge.maxLevel()));
    }
}
