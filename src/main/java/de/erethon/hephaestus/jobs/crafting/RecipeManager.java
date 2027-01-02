package de.erethon.hephaestus.jobs.crafting;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.Materials;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class RecipeManager {

    // Job ID to its recipes by ID. Several jobs may have a recipe with the same ID.
    private final Map<String, Map<String, JobRecipe>> recipesByJob = new LinkedHashMap<>();
    /** Item ID to item level to orb slots, also of recipes that are hidden. */
    private final Map<String, TreeMap<Integer, String>> socketPatterns = new HashMap<>();
    private final File recipesDirectory;

    public RecipeManager(File recipesDirectory) {
        this.recipesDirectory = recipesDirectory;
        loadRecipes();
    }

    private void loadRecipes() {
        if (!recipesDirectory.exists()) {
            recipesDirectory.mkdirs();
            Hephaestus.log("Created recipes directory at: " + recipesDirectory.getPath());
        }

        recipesByJob.clear();
        socketPatterns.clear();

        List<File> recipeFiles = findAllYmlFiles(recipesDirectory);

        if (recipeFiles.isEmpty()) {
            Hephaestus.log("No recipe files found in " + recipesDirectory.getPath());
            return;
        }

        int totalLoaded = 0;
        for (File file : recipeFiles) {
            int loaded = loadRecipesFromFile(file);
            totalLoaded += loaded;
        }

        for (JobRecipe recipe : getAllRecipes()) {
            for (RecipeResult made : recipe.allResults()) {
                if (made.getItemId() == null || made.getSocketPattern() == null || made.getSocketPattern().isBlank()) continue;
                socketPatterns.computeIfAbsent(made.getItemId(), id -> new TreeMap<>()).putIfAbsent(made.getItemLevel(), made.getSocketPattern());
            }
        }

        int hidden = totalLoaded - hideUnobtainable(recipesByJob, Materials.current().unobtainable());
        Hephaestus.log("Loaded " + totalLoaded + " recipes from " + recipeFiles.size() + " file(s)"
                + (hidden > 0 ? ", hid " + hidden + " of them that need items nobody can get" : ""));
    }

    /**
     * Removes recipes that need something nobody can get, and then those that need what only such recipes make.
     *
     * @return how many recipes are left
     */
    static int hideUnobtainable(Map<String, Map<String, JobRecipe>> recipesByJob, Set<String> unobtainable) {
        Set<String> missing = new HashSet<>(unobtainable);
        Set<String> crafted = possibleResults(recipesByJob);
        boolean changed = true;
        while (changed) {
            for (Map<String, JobRecipe> recipes : recipesByJob.values()) {
                for (Iterator<Map.Entry<String, JobRecipe>> iterator = recipes.entrySet().iterator(); iterator.hasNext(); ) {
                    Map.Entry<String, JobRecipe> entry = iterator.next();
                    JobRecipe left = entry.getValue().without(missing);
                    if (left == null) {
                        iterator.remove();
                    } else {
                        entry.setValue(left);
                    }
                }
            }
            Set<String> gone = new HashSet<>(crafted);
            gone.removeAll(possibleResults(recipesByJob));
            changed = missing.addAll(gone);
        }
        return recipesByJob.values().stream().mapToInt(Map::size).sum();
    }

    private static Set<String> possibleResults(Map<String, Map<String, JobRecipe>> recipesByJob) {
        return recipesByJob.values().stream().flatMap(recipes -> recipes.values().stream())
                .flatMap(recipe -> recipe.possibleResults().stream()).collect(Collectors.toSet());
    }

    /**
     * Recursively finds all .yml files in the given directory and subdirectories
     */
    private List<File> findAllYmlFiles(File directory) {
        List<File> ymlFiles = new ArrayList<>();

        if (!directory.exists() || !directory.isDirectory()) {
            return ymlFiles;
        }

        File[] files = directory.listFiles();
        if (files == null) {
            return ymlFiles;
        }

        for (File file : files) {
            if (file.isDirectory()) {
                // Recursively search subdirectories
                ymlFiles.addAll(findAllYmlFiles(file));
            } else if (file.isFile() && file.getName().toLowerCase().endsWith(".yml")) {
                ymlFiles.add(file);
            }
        }

        return ymlFiles;
    }

    /**
     * Loads recipes from a single YAML file
     * @param file the file to load recipes from
     * @return the number of recipes loaded from this file
     */
    private int loadRecipesFromFile(File file) {
        int loadedCount = 0;

        try {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection recipesSection = config.getConfigurationSection("recipes");

            if (recipesSection == null) {
                Hephaestus.log("No recipes section found in " + file.getName());
                return 0;
            }

            for (String key : recipesSection.getKeys(false)) {
                ConfigurationSection recipeSection = recipesSection.getConfigurationSection(key);
                if (recipeSection != null) {
                    try {
                        JobRecipe recipe = JobRecipe.deserialize(key, recipeSection);

                        JobRecipe previous = recipesByJob.computeIfAbsent(recipe.getJobId(), k -> new LinkedHashMap<>())
                                .put(recipe.getId(), recipe);
                        if (previous != null) {
                            Hephaestus.log("Warning: Duplicate recipe ID '" + recipe.getId() + "' for job '" + recipe.getJobId() +
                                    "' found in " + file.getName() + " - overwriting previous definition");
                        }

                        loadedCount++;
                    } catch (Exception e) {
                        Hephaestus.log("Failed to load recipe '" + key + "' from " + file.getName() + ": " + e.getMessage());
                        e.printStackTrace();
                    }
                }
            }

            if (loadedCount > 0) {
                Hephaestus.log("Loaded " + loadedCount + " recipe(s) from " + file.getName());
            }
        } catch (Exception e) {
            Hephaestus.log("Failed to load recipe file " + file.getName() + ": " + e.getMessage());
            e.printStackTrace();
        }

        return loadedCount;
    }


    /** @return the orb slots of the item when it is crafted at this level, or at the closest one, or null if it gets none */
    public @Nullable String getSocketPattern(String itemId, int level) {
        TreeMap<Integer, String> byLevel = socketPatterns.get(itemId);
        if (byLevel == null) return null;
        Map.Entry<Integer, String> closest = byLevel.floorEntry(level);
        return closest == null ? byLevel.firstEntry().getValue() : closest.getValue();
    }

    /** @return the most orb slots any of these items gets when it is crafted at the closest level, or null if none of them gets any */
    public @Nullable String getSocketPattern(Predicate<String> itemIds, int level) {
        TreeMap<Integer, String> byLevel = new TreeMap<>();
        socketPatterns.forEach((id, patterns) -> {
            if (itemIds.test(id)) patterns.forEach((at, pattern) -> byLevel.merge(at, pattern, (a, b) -> b.length() > a.length() ? b : a));
        });
        if (byLevel.isEmpty()) return null;
        Map.Entry<Integer, String> closest = byLevel.floorEntry(level);
        return closest == null ? byLevel.firstEntry().getValue() : closest.getValue();
    }

    public JobRecipe getRecipe(String jobId, String recipeId) {
        return recipesByJob.getOrDefault(jobId, Map.of()).get(recipeId);
    }

    public Collection<JobRecipe> getAllRecipes() {
        return recipesByJob.values().stream().flatMap(recipes -> recipes.values().stream()).toList();
    }

    public List<JobRecipe> getRecipesForJob(String jobId) {
        return new ArrayList<>(recipesByJob.getOrDefault(jobId, Map.of()).values());
    }

    public List<JobRecipe> getDiscoverableRecipesForJob(String jobId) {
        return getRecipesForJob(jobId).stream()
                .filter(JobRecipe::isDiscoverable)
                .collect(Collectors.toList());
    }

    public List<JobRecipe> getRecipesForJobAndLevel(String jobId, int level) {
        return getRecipesForJob(jobId).stream()
                .filter(recipe -> recipe.getRequiredLevel() <= level)
                .collect(Collectors.toList());
    }

    /**
     * Attempts to discover a recipe based on provided ingredients
     * @param jobId the job to search recipes for
     * @param ingredients the ingredients provided
     * @return the discovered recipe, or null if no match found
     */
    public JobRecipe discoverRecipe(String jobId, List<ItemStack> ingredients) {
        List<JobRecipe> discoverableRecipes = getDiscoverableRecipesForJob(jobId);

        for (JobRecipe recipe : discoverableRecipes) {
            if (recipe.matchesIngredients(ingredients)) {
                return recipe;
            }
        }

        return null;
    }

    /**
     * Discover a recipe using multiple ingredients (new method for improved discovery)
     * @param jobId the job ID to search recipes for
     * @param ingredients list of item stacks provided for discovery
     * @return discovered recipe or null if none found
     */
    public JobRecipe discoverRecipeWithIngredients(String jobId, List<ItemStack> ingredients) {
        return discoverAllRecipesWithIngredients(jobId, ingredients).stream().findFirst().orElse(null);
    }

    /**
     * Discover all recipes that match the given ingredients
     * @param jobId the job ID to search recipes for
     * @param ingredients list of item stacks provided for discovery
     * @return list of all discovered recipes (may be empty)
     */
    public List<JobRecipe> discoverAllRecipesWithIngredients(String jobId, List<ItemStack> ingredients) {
        return getDiscoverableRecipesForJob(jobId).stream()
                .filter(recipe -> recipe.matchesIngredientsForDiscovery(ingredients))
                .toList();
    }

    /**
     * @return true if the ingredients are the right ones for a recipe, but there are too few of them
     */
    public boolean needsMoreForDiscovery(String jobId, List<ItemStack> ingredients) {
        return getDiscoverableRecipesForJob(jobId).stream()
                .anyMatch(recipe -> recipe.hasAllKindsForDiscovery(ingredients) && !recipe.matchesIngredientsForDiscovery(ingredients));
    }

    /**
     * @return the other jobs with a recipe for the ingredients
     */
    public List<String> getOtherJobsForDiscovery(String jobId, List<ItemStack> ingredients) {
        return recipesByJob.keySet().stream()
                .filter(other -> !other.equals(jobId))
                .filter(other -> !discoverAllRecipesWithIngredients(other, ingredients).isEmpty())
                .toList();
    }

    public void reloadRecipes() {
        loadRecipes();
    }

    public boolean hasRecipe(String recipeId) {
        return recipesByJob.values().stream().anyMatch(recipes -> recipes.containsKey(recipeId));
    }
}
