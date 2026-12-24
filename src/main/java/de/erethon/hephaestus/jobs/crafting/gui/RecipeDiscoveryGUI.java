package de.erethon.hephaestus.jobs.crafting.gui;

import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.jobs.CharacterJob;
import de.erethon.hephaestus.jobs.HJob;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.jobs.crafting.JobRecipe;
import de.erethon.hephaestus.jobs.crafting.PlayerCraftingProgress;
import de.erethon.hephaestus.jobs.crafting.RecipeManager;
import de.erethon.hephaestus.jobs.crafting.RecipeResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class RecipeDiscoveryGUI implements InventoryHolder, Listener {

    private final Hephaestus plugin;
    private final RecipeManager recipeManager;
    private final PlayerCraftingProgress progressManager;
    private final Player player;
    private final Inventory inventory;

    // The five circles around the result
    private static final int[] DISCOVERY_SLOTS = {4, 11, 15, 39, 41};
    private static final int RESULT_SLOT = 22;
    private static final int CRAFTING_STATION_BUTTON_SLOT = 45;
    private static final int DISCOVER_BUTTON_SLOT = 49;
    private static final int CLEAR_BUTTON_SLOT = 53;

    public RecipeDiscoveryGUI(Hephaestus plugin, Player player) {
        this.plugin = plugin;
        this.recipeManager = plugin.getRecipeManager();
        this.progressManager = plugin.getPlayerCraftingProgress();
        this.player = player;
        this.inventory = Bukkit.createInventory(this, 54,
            CraftingMenuStyle.discoveryTitle(CraftingMenuStyle.message(player, "discovery.title")));

        setupInterface();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void setupInterface() {
        for (int i = 0; i < 54; i++) {
            if (!isDiscoverySlot(i)) {
                inventory.setItem(i, CraftingMenuStyle.picture("blank"));
            }
        }
        inventory.setItem(DISCOVER_BUTTON_SLOT, CraftingMenuStyle.icon("discover", message("gui.discovery.discover.title"),
                message("discovery.hint.slots"), message("discovery.hint.stacks"), message("discovery.hint.amount")));
        inventory.setItem(CLEAR_BUTTON_SLOT, CraftingMenuStyle.icon("clear", message("gui.discovery.clear.title"),
                message("gui.discovery.clear.lore")));
        inventory.setItem(CRAFTING_STATION_BUTTON_SLOT, CraftingMenuStyle.icon("station", message("gui.discovery.crafting.title"),
                message("gui.discovery.crafting.lore1"), message("gui.discovery.crafting.lore2")));
        setResultSlot(null);
    }

    private Component message(String key, Component... arguments) {
        return CraftingMenuStyle.message(player, key, arguments);
    }

    private void tell(NamedTextColor color, String key, Component... arguments) {
        player.sendMessage(message(key, arguments).color(color));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!event.getInventory().equals(inventory)) return;

        int slot = event.getRawSlot();

        if (slot >= 0 && slot < 54) {
            if (slot == DISCOVER_BUTTON_SLOT) {
                event.setCancelled(true);
                attemptDiscovery();
            } else if (slot == CLEAR_BUTTON_SLOT) {
                event.setCancelled(true);
                clearSlots();
            } else if (slot == CRAFTING_STATION_BUTTON_SLOT) {
                event.setCancelled(true);
                new CraftingStationGUI(plugin, player).open();
            } else if (slot == RESULT_SLOT) {
                event.setCancelled(true);
            } else if (!isDiscoverySlot(slot)) {
                event.setCancelled(true);
            }
        }
        // Would collect matching items from the result slot too
        if (event.getClick() == ClickType.DOUBLE_CLICK) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().equals(inventory)
                && event.getRawSlots().stream().anyMatch(slot -> slot < 54 && !isDiscoverySlot(slot))) {
            event.setCancelled(true);
        }
    }

    private void attemptDiscovery() {
        List<ItemStack> ingredients = getIngredients();
        if (ingredients.isEmpty()) {
            tell(NamedTextColor.RED, "discovery.empty");
            return;
        }

        plugin.getLogger().info("Attempting recipe discovery for player " + player.getName());
        plugin.getLogger().info("Ingredients provided: " + ingredients.size());

        // Debug: log each ingredient
        for (int i = 0; i < ingredients.size(); i++) {
            ItemStack stack = ingredients.get(i);
            plugin.getLogger().info("  Ingredient " + i + ": " + stack.getType() + " x" + stack.getAmount());
            String itemId = HItemUtil.getItemId(stack);
            if (itemId != null) {
                plugin.getLogger().info("    -> HItemStack ID: " + itemId);
            } else {
                plugin.getLogger().info("    -> Not an HItemStack (vanilla item)");
            }
        }

        JobCharacterBridgeUtil.getCharacterJobRecord(player).thenAccept(characterJob -> {
            if (characterJob == null) {
                runSync(() -> tell(NamedTextColor.RED, "discovery.job_required"));
                return;
            }

            String jobId = characterJob.job().getId();
            plugin.getLogger().info("Player job: " + jobId);

            // Use the new discovery method that returns ALL recipes with matching ingredients
            List<JobRecipe> discoveredRecipes = recipeManager.discoverAllRecipesWithIngredients(jobId, ingredients);

            if (discoveredRecipes.isEmpty()) {
                plugin.getLogger().info("No recipes discovered with these ingredients.");
                boolean tooFew = recipeManager.needsMoreForDiscovery(jobId, ingredients);
                List<Component> otherJobs = tooFew ? List.of() : recipeManager.getOtherJobsForDiscovery(jobId, ingredients).stream()
                        .map(plugin.getJobManager()::getJob)
                        .filter(Objects::nonNull)
                        .map(HJob::getTranslatableName)
                        .toList();
                runSync(() -> {
                    if (otherJobs.isEmpty()) {
                        tell(NamedTextColor.YELLOW, tooFew ? "discovery.too_few" : "discovery.nothing");
                    } else {
                        tell(NamedTextColor.YELLOW, "discovery.other_job",
                                Component.join(JoinConfiguration.commas(true), otherJobs), characterJob.job().getTranslatableName());
                    }
                    setResultSlot(null);
                });
                return;
            }

            plugin.getLogger().info("Found " + discoveredRecipes.size() + " recipe(s) with matching ingredients");

            HCharacter character = characterJob.character();

            // Process all discovered recipes
            processMultipleRecipeDiscoveries(character, characterJob, discoveredRecipes);
        });
    }

    private void processMultipleRecipeDiscoveries(HCharacter character, CharacterJob characterJob, List<JobRecipe> recipes) {
        CompletableFuture<Integer> levelFuture = JobCharacterBridgeUtil.getJobLevel(characterJob);
        List<CompletableFuture<DiscoveryState>> stateFutures = recipes.stream()
                .map(recipe -> progressManager.hasDiscoveredRecipe(character.getCharacterID(), recipe.getId())
                        .thenCombine(levelFuture, (alreadyDiscovered, level) -> new DiscoveryState(recipe, alreadyDiscovered, level)))
                .toList();

        CompletableFuture.allOf(stateFutures.toArray(CompletableFuture[]::new)).thenRun(() -> {
            List<JobRecipe> newlyDiscovered = new ArrayList<>();
            List<JobRecipe> alreadyKnown = new ArrayList<>();
            List<JobRecipe> levelTooLow = new ArrayList<>();

            for (CompletableFuture<DiscoveryState> future : stateFutures) {
                DiscoveryState state = future.join();
                if (state.alreadyDiscovered()) {
                    alreadyKnown.add(state.recipe());
                } else if (state.level() < state.recipe().getRequiredLevel()) {
                    levelTooLow.add(state.recipe());
                } else {
                    newlyDiscovered.add(state.recipe());
                }
            }

            CompletableFuture<?>[] discoverFutures = newlyDiscovered.stream()
                    .map(recipe -> progressManager.discoverRecipe(character.getCharacterID(), recipe.getId()))
                    .toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(discoverFutures)
                    .thenRun(() -> runSync(() -> handleDiscoveryResults(character, characterJob, newlyDiscovered, alreadyKnown, levelTooLow)));
        });
    }

    private record DiscoveryState(JobRecipe recipe, boolean alreadyDiscovered, int level) {
    }

    private void handleDiscoveryResults(HCharacter character, CharacterJob characterJob,
                                       List<JobRecipe> newlyDiscovered,
                                       List<JobRecipe> alreadyKnown,
                                       List<JobRecipe> levelTooLow) {
        // Discover all new recipes
        long totalXp = 0;
        for (JobRecipe recipe : newlyDiscovered) {
            long discoveryXp = recipe.getBaseExperience() / 4;
            totalXp += discoveryXp;
        }

        // Send feedback to player
        if (!newlyDiscovered.isEmpty()) {
            for (JobRecipe recipe : newlyDiscovered) {
                tell(NamedTextColor.GREEN, "discovery.found", Component.text(recipe.getDisplayName()));
            }
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);

            if (totalXp > 0) {
                totalXp = JobCharacterBridgeUtil.grantJobExperience(characterJob, totalXp);
                tell(NamedTextColor.AQUA, "discovery.experience", Component.text(totalXp));
            }

            // Show the first discovered recipe in the result slot
            showRecipeResult(newlyDiscovered.get(0));
        }

        if (!alreadyKnown.isEmpty()) {
            for (JobRecipe recipe : alreadyKnown) {
                tell(NamedTextColor.YELLOW, "discovery.known", Component.text(recipe.getDisplayName()));
            }

            // If no new recipes, show the first known recipe
            if (newlyDiscovered.isEmpty() && !alreadyKnown.isEmpty()) {
                showRecipeResult(alreadyKnown.get(0));
            }
        }

        if (!levelTooLow.isEmpty()) {
            int level = levelTooLow.stream().mapToInt(JobRecipe::getRequiredLevel).min().orElseThrow();
            tell(NamedTextColor.RED, "discovery.level", Component.text(levelTooLow.size()), Component.text(level));
        }
    }

    private void showRecipeResult(JobRecipe recipe) {
        RecipeResult recipeResult = recipe.getDisplayResult();
        if (recipeResult == null || recipeResult.getItemId() == null) {
            plugin.getLogger().warning("Recipe '" + recipe.getId() + "' has no valid result to display");
            setResultSlot(null);
            return;
        }
        ItemStack resultStack = HItemUtil.createItemStack(recipeResult.getItemId(), recipeResult.getAmount());
        if (resultStack == null || resultStack.getType().isAir()) {
            plugin.getLogger().warning("Recipe '" + recipe.getId() + "' result item '" + recipeResult.getItemId() + "' cannot be created");
            setResultSlot(null);
            return;
        }
        setResultSlot(resultStack);
    }

    private void setResultSlot(ItemStack item) {
        inventory.setItem(RESULT_SLOT, item != null ? item
                : CraftingMenuStyle.icon("unknown", message("gui.discovery.result.title"), message("gui.discovery.result.lore")));
    }

    private void clearSlots() {
        for (int slot : DISCOVERY_SLOTS) {
            ItemStack current = inventory.getItem(slot);
            if (current != null) {
                inventory.setItem(slot, null);
                CraftingMenuStyle.give(player, current);
            }
        }
        setResultSlot(null);
    }

    private List<ItemStack> getIngredients() {
        List<ItemStack> ingredients = new ArrayList<>();
        for (int slot : DISCOVERY_SLOTS) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && !item.getType().isAir()) {
                ingredients.add(item.clone());
            }
        }
        return ingredients;
    }

    private boolean isDiscoverySlot(int slot) {
        for (int discoverySlot : DISCOVERY_SLOTS) {
            if (slot == discoverySlot) {
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().equals(inventory)) {
            close();
        }
    }

    /** Gives back the ingredients. */
    public void close() {
        clearSlots();
        HandlerList.unregisterAll(this);
    }

    public void open() {
        player.openInventory(inventory);
    }

    private void runSync(Runnable runnable) {
        if (Bukkit.isPrimaryThread()) {
            runnable.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, runnable);
        }
    }
}
