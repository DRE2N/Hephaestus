package de.erethon.hephaestus.jobs.crafting.gui;

import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.events.HJobCraftItemEvent;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.jobs.JobBoosts;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.jobs.crafting.JobRecipe;
import de.erethon.hephaestus.jobs.crafting.PlayerCraftingProgress;
import de.erethon.hephaestus.jobs.crafting.RecipeIngredient;
import de.erethon.hephaestus.jobs.crafting.RecipeManager;
import de.erethon.hephaestus.jobs.crafting.RecipeResult;
import de.erethon.hephaestus.utils.CharacterInventory;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.minecraft.resources.Identifier;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;

public class CraftingStationGUI implements InventoryHolder, Listener {

    private final Hephaestus plugin;
    private final RecipeManager recipeManager;
    private final PlayerCraftingProgress progressManager;
    private final Player player;
    private final Inventory inventory;

    private List<JobRecipe> availableRecipes = new ArrayList<>();
    private int currentPage = 0;
    private JobRecipe selectedRecipe = null;
    private int craftQuantity = 1;

    private JobRecipe currentlyCrafting = null;
    private RecipeResult craftingResult = null;
    private int craftingProgress = 0;
    private int totalCraftingTime = 0;
    private BukkitTask progressTask = null;
    // Stays set once crafting starts: a new menu opens when the piece is finished
    private boolean locked = false;
    // Given back if the menu closes before the piece is finished
    private final List<ItemStack> usedIngredients = new ArrayList<>();
    private Component shownTitle;
    private BukkitTask ingredientTask = null;
    private int shownIngredients;
    private final String reopenedRecipeId;

    // Recipe display slots - 4 rows x 9 columns (36 slots total)
    private static final int[] ACTUAL_RECIPE_SLOTS = {
        0, 1, 2, 3, 4, 5, 6, 7, 8,
        9, 10, 11, 12, 13, 14, 15, 16, 17,
        18, 19, 20, 21, 22, 23, 24, 25, 26,
        27, 28, 29, 30, 31, 32, 33, 34, 35
    };

    // Row 5: Control buttons (slots 36-44)
    private static final int QUANTITY_DECREASE_SLOT = 36;
    private static final int QUANTITY_DISPLAY_SLOT = 37;
    private static final int QUANTITY_INCREASE_SLOT = 38;
    private static final int CRAFT_BUTTON_SLOT = 40;
    private static final int CRAFT_RESULT_SLOT = 42;

    // Row 6: Navigation and utility buttons (slots 45-53)
    private static final int DISCOVERY_BUTTON_SLOT = 45;
    private static final int PREV_PAGE_SLOT = 48;
    private static final int NEXT_PAGE_SLOT = 50;

    // The forge is painted by items that are drawn larger than their slot. Later slots are drawn on top.
    private static final int FORGE_SLOT = 13;
    private static final int WORKPIECE_SLOT = 22;
    private static final int HAMMER_SLOT = 31;
    private static final int HEAT_SLOT = 51;
    private static final int TICKS_PER_FRAME = 2;

    private static final int RECIPES_PER_PAGE = 36;

    public CraftingStationGUI(Hephaestus plugin, Player player) {
        this(plugin, player, 0, null);
    }

    /** Opens the menu where the player left it. */
    private CraftingStationGUI(Hephaestus plugin, Player player, int page, String recipeId) {
        this.currentPage = page;
        this.reopenedRecipeId = recipeId;
        this.plugin = plugin;
        this.recipeManager = plugin.getRecipeManager();
        this.progressManager = plugin.getPlayerCraftingProgress();
        this.player = player;
        this.shownTitle = CraftingMenuStyle.stationTitle(message("station.title"), -1);
        this.inventory = Bukkit.createInventory(this, 54, shownTitle);

        setupInterface();
        loadPlayerRecipes();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void setupInterface() {
        // Cover the slots between the buttons
        for (int i = RECIPES_PER_PAGE; i < 54; i++) {
            inventory.setItem(i, CraftingMenuStyle.picture("blank"));
        }

        setupDiscoveryButton();
        setupCraftButton();
        setupResultSlot();
        setupQuantityControls();
        updateNavigationButtons();
    }

    private Component message(String key, Component... arguments) {
        return CraftingMenuStyle.message(player, key, arguments);
    }

    private static Component number(Object value) {
        return Component.text(String.valueOf(value));
    }

    private void tell(NamedTextColor color, String key, Component... arguments) {
        player.sendMessage(message(key, arguments).color(color));
    }

    private void setupQuantityControls() {
        inventory.setItem(QUANTITY_DECREASE_SLOT, CraftingMenuStyle.icon("minus", message("gui.quantity.decrease.title"),
                message("gui.quantity.decrease.lore1"), message("gui.quantity.decrease.lore2"), message("station.quantity_shift")));
        inventory.setItem(QUANTITY_INCREASE_SLOT, CraftingMenuStyle.icon("plus", message("gui.quantity.increase.title"),
                message("gui.quantity.increase.lore1"), message("gui.quantity.increase.lore2"), message("station.quantity_shift")));
        updateQuantityDisplay();
    }

    private void updateQuantityDisplay() {
        List<Component> lore = new ArrayList<>();
        lore.add(message("gui.quantity.display.lore1"));
        if (selectedRecipe != null) {
            lore.add(Component.empty());
            lore.add(message("gui.quantity.display.total_ingredients"));
            for (var ingredient : selectedRecipe.getIngredients()) {
                lore.add(Component.text("• " + ingredient.getAmount() * craftQuantity + "x ").append(ingredientName(ingredient)));
            }
        }
        ItemStack quantityDisplay = CraftingMenuStyle.icon("quantity",
                message("gui.quantity.display.title", number(craftQuantity)), lore);
        // The stack size shows the quantity
        quantityDisplay.setData(DataComponentTypes.MAX_STACK_SIZE, Math.max(1, Math.min(99, craftQuantity)));
        quantityDisplay.setAmount(Math.max(1, Math.min(99, craftQuantity)));
        inventory.setItem(QUANTITY_DISPLAY_SLOT, quantityDisplay);
    }

    private Component ingredientName(RecipeIngredient ingredient) {
        return ingredient.isChoice()
                ? message("station.any_of", Component.text(ingredient.getChoice().getChoiceId()))
                : Component.text(getItemDisplayName(ingredient.getItemId()));
    }

    /**
     * Helper method to get the display name of an item from its ID.
     */
    private String getItemDisplayName(String itemId) {
        if (itemId == null) {
            return "unknown";
        }
        String id = itemId.replace(":", ".");
        Component displayName = GlobalTranslator.render(Component.translatable("hephaestus.item." + id + ".name"), player.locale());
        return PlainTextComponentSerializer.plainText().serialize(displayName);
    }

    private void setupDiscoveryButton() {
        inventory.setItem(DISCOVERY_BUTTON_SLOT, CraftingMenuStyle.icon("research", message("gui.discovery.title"),
                message("gui.discovery.lore1"), message("gui.discovery.lore2")));
    }

    private void setupCraftButton() {
        inventory.setItem(CRAFT_BUTTON_SLOT, CraftingMenuStyle.icon("craft_off", message("gui.craft.title"),
                message("gui.craft.lore1"), message("gui.craft.lore2")));
    }

    private void setupResultSlot() {
        inventory.setItem(CRAFT_RESULT_SLOT, CraftingMenuStyle.icon("unknown", message("gui.result.title"), message("gui.result.lore")));
    }

    private void loadPlayerRecipes() {
        JobCharacterBridgeUtil.getCharacterJobRecord(player).thenAccept(characterJob -> {
            if (characterJob == null) {
                runSync(() -> tell(NamedTextColor.RED, "station.job_required"));
                return;
            }

            HCharacter character = characterJob.character();
            String jobId = characterJob.job().getId();

            CompletableFuture<Set<String>> discoveredFuture = progressManager.getDiscoveredRecipes(character.getCharacterID());
            CompletableFuture<Integer> levelFuture = JobCharacterBridgeUtil.getJobLevel(characterJob);

            CompletableFuture.allOf(discoveredFuture, levelFuture).thenRun(() -> {
                try {
                    Set<String> discovered = discoveredFuture.get();
                    int level = levelFuture.get();

                    List<JobRecipe> allJobRecipes = recipeManager.getRecipesForJob(jobId);
                    List<JobRecipe> loadedRecipes = allJobRecipes.stream()
                            .filter(recipe -> discovered.contains(recipe.getId()) && recipe.getRequiredLevel() <= level)
                            .sorted(Comparator.comparing(JobRecipe::getRequiredLevel).thenComparing(JobRecipe::getId))
                            .toList();

                    runSync(() -> {
                        availableRecipes = loadedRecipes;
                        if (currentPage > lastPage()) {
                            currentPage = 0;
                        }
                        updateRecipeDisplay();
                        availableRecipes.stream().filter(recipe -> selectedRecipe == null && recipe.getId().equals(reopenedRecipeId))
                                .findFirst().ifPresent(this::selectRecipe);
                    });
                } catch (Exception e) {
                    plugin.getLogger().warning("Failed to load player recipes: " + e.getMessage());
                    e.printStackTrace();
                }
            });
        });
    }

    private void updateRecipeDisplay() {
        // Clear all recipe slots
        for (int slot : ACTUAL_RECIPE_SLOTS) {
            inventory.setItem(slot, null);
        }

        int startIndex = currentPage * RECIPES_PER_PAGE;
        int endIndex = Math.min(startIndex + RECIPES_PER_PAGE, availableRecipes.size());

        for (int i = startIndex; i < endIndex; i++) {
            JobRecipe recipe = availableRecipes.get(i);
            int slotIndex = i - startIndex;
            if (slotIndex >= ACTUAL_RECIPE_SLOTS.length) continue;
            try {
                ItemStack recipeItem = createRecipeDisplayItem(recipe);
                inventory.setItem(ACTUAL_RECIPE_SLOTS[slotIndex], recipeItem);
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to create display item for recipe '" + recipe.getId() + "': " + e.getMessage());
                ItemStack errorItem = CraftingMenuStyle.icon("clear",
                    Component.text(recipe.getId(), NamedTextColor.RED),
                    message("station.recipe_error"));
                inventory.setItem(ACTUAL_RECIPE_SLOTS[slotIndex], errorItem);
            }
        }

        updateNavigationButtons();
        refreshTitle();
    }

    private ItemStack createRecipeDisplayItem(JobRecipe recipe) {
        ItemStack displayItem;

        // Use getDisplayResult() to handle both fixed and dynamic recipes
        RecipeResult displayResult = recipe.getDisplayResult();

        if (displayResult != null && displayResult.getItemId() != null) {
            displayItem = createResultStack(displayResult, 1);
            if (displayItem == null || displayItem.getType().isAir()) {
                plugin.getLogger().warning("Item '" + displayResult.getItemId() + "' referenced in recipe '" + recipe.getId() + "' cannot be created");
                displayItem = createInvalidRecipeItem(recipe, "Unknown result item: " + displayResult.getItemId());
            }
        } else {
            plugin.getLogger().warning("Recipe '" + recipe.getId() + "' has no valid display result - check configuration");
            displayItem = createInvalidRecipeItem(recipe, "Missing result");
        }

        if (displayResult != null && displayResult.getItemId() != null && plugin.getLibrary().get(displayResult.getItemId()) != null) {
            String resultId = displayResult.getItemId().replace(":", ".");
            displayItem.setData(DataComponentTypes.ITEM_NAME, Component.translatable("hephaestus.item." + resultId + ".name"));
        } else if (displayResult == null || displayResult.getItemId() == null) {
            displayItem.setData(DataComponentTypes.ITEM_NAME,
                Component.text("[Invalid Recipe: " + recipe.getId() + "]", NamedTextColor.RED));
        }

        List<Component> lore = new ArrayList<>();
        lore.add(message("station.recipe.level", number(recipe.getRequiredLevel())));
        lore.add(message("station.recipe.experience", number(recipe.getBaseExperience())));
        lore.add(message("station.recipe.time", number(recipe.getCraftingTime() / 20.0)));
        lore.add(Component.empty());
        lore.add(message("station.recipe.ingredients").color(CraftingMenuStyle.TITLE_COLOR));
        for (var ingredient : recipe.getIngredients()) {
            Component amount = Component.text("• " + ingredient.getAmount() + "x ");
            if (!ingredient.isChoice()) {
                lore.add(amount.append(ingredientName(ingredient)));
                continue;
            }
            lore.add(amount.append(message("station.recipe.one_of")));
            for (var option : ingredient.getChoice().getOptions()) {
                Component line = Component.text("  - " + getItemDisplayName(option.getItemId()));
                if (option.getMinLevel() > 0) {
                    line = line.append(Component.text(" (")).append(message("station.recipe.level", number(option.getMinLevel()))).append(Component.text(")"));
                }
                lore.add(line);
            }
        }
        lore.add(Component.empty());
        lore.add(message("station.recipe.select").color(CraftingMenuStyle.GOOD_COLOR));
        displayItem.setData(DataComponentTypes.LORE, CraftingMenuStyle.lore(lore));

        return displayItem;
    }

    private ItemStack createInvalidRecipeItem(JobRecipe recipe, String reason) {
        return CraftingMenuStyle.icon("clear",
                Component.text(recipe.getDisplayName(), CraftingMenuStyle.BAD_COLOR),
                Component.text(reason),
                Component.text("Recipe: " + recipe.getId(), NamedTextColor.DARK_GRAY));
    }

    private int lastPage() {
        return Math.max(0, (availableRecipes.size() - 1) / RECIPES_PER_PAGE);
    }

    private void updateNavigationButtons() {
        Component page = message("station.page", number(currentPage + 1), number(lastPage() + 1));
        inventory.setItem(PREV_PAGE_SLOT, CraftingMenuStyle.icon(currentPage > 0 ? "previous" : "previous_off", message("gui.nav.previous"), page));
        inventory.setItem(NEXT_PAGE_SLOT, CraftingMenuStyle.icon(currentPage < lastPage() ? "next" : "next_off", message("gui.nav.next"), page));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    // A click that something else has cancelled, such as combat mode, must not start anything here
    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!event.getInventory().equals(inventory)) return;

        int slot = event.getRawSlot();

        // Cancel all clicks in the GUI inventory
        if (slot >= 0 && slot < 54) {
            event.setCancelled(true);
            if (locked) {
                return;
            }

            if (slot == PREV_PAGE_SLOT && currentPage > 0) {
                currentPage--;
                updateRecipeDisplay();
            } else if (slot == NEXT_PAGE_SLOT) {
                if (currentPage < lastPage()) {
                    currentPage++;
                    updateRecipeDisplay();
                }
            } else if (slot == QUANTITY_DECREASE_SLOT) {
                adjustQuantity(event.getClick() == ClickType.SHIFT_LEFT ? -10 : -1);
            } else if (slot == QUANTITY_INCREASE_SLOT) {
                adjustQuantity(event.getClick() == ClickType.SHIFT_LEFT ? 10 : 1);
            } else if (slot == DISCOVERY_BUTTON_SLOT) {
                new RecipeDiscoveryGUI(plugin, player).open();
            } else if (slot == CRAFT_BUTTON_SLOT) {
                if (selectedRecipe != null && canCraftQuantity()) {
                    startCrafting();
                }
            } else if (isRecipeSlot(slot)) {
                selectRecipeFromSlot(slot);
            }
            // QUANTITY_DISPLAY_SLOT and CRAFT_RESULT_SLOT are display only, no action needed
            return;
        }
        // These would move items into or out of the menu
        if (event.isShiftClick() || event.getClick() == ClickType.DOUBLE_CLICK) {
            event.setCancelled(true);
        }
        if (selectedRecipe != null && !locked) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!locked) {
                    updateResultDisplay();
                    updateCraftButton();
                }
            }, 1L);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().equals(inventory) && event.getRawSlots().stream().anyMatch(slot -> slot < 54)) {
            event.setCancelled(true);
        }
    }

    private void adjustQuantity(int change) {
        int newQuantity = Math.max(1, Math.min(99, craftQuantity + change));
        if (newQuantity != craftQuantity) {
            craftQuantity = newQuantity;
            updateQuantityDisplay();
            updateCraftButton();
            updateResultDisplay();

            // Play sound feedback
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
        }
    }

    private void updateResultDisplay() {
        if (selectedRecipe != null) {
            // Calculate result based on current ingredients
            List<ItemStack> ingredients = getIngredientsFromSlots();
            RecipeResult result;

            if (!ingredients.isEmpty()) {
                result = selectedRecipe.calculateResult(ingredients);
            } else {
                result = selectedRecipe.getDisplayResult();
            }

            inventory.setItem(CRAFT_RESULT_SLOT, createResultDisplayItem(selectedRecipe, result, craftQuantity));
        }
    }

    private boolean canCraftQuantity() {
        return selectedRecipe != null && buildConsumptionPlan() != null;
    }

    private void selectRecipeFromSlot(int slot) {
        for (int i = 0; i < ACTUAL_RECIPE_SLOTS.length; i++) {
            if (ACTUAL_RECIPE_SLOTS[i] == slot) {
                int recipeIndex = currentPage * RECIPES_PER_PAGE + i;
                if (recipeIndex < availableRecipes.size()) {
                    selectRecipe(availableRecipes.get(recipeIndex));
                }
                break;
            }
        }
    }

    private void selectRecipe(JobRecipe recipe) {
        this.selectedRecipe = recipe;
        this.craftQuantity = 1; // Reset quantity when selecting new recipe

        // Calculate result based on ingredients (handles both fixed and dynamic results)
        List<ItemStack> ingredients = getIngredientsFromSlots();
        RecipeResult result;

        // If we have ingredients, calculate based on them; otherwise use display result
        if (!ingredients.isEmpty()) {
            result = recipe.calculateResult(ingredients);
        } else {
            result = recipe.getDisplayResult();
        }

        inventory.setItem(CRAFT_RESULT_SLOT, createResultDisplayItem(recipe, result, craftQuantity));

        updateQuantityDisplay();
        updateCraftButton();
        refreshTitle();
    }

    private ItemStack createResultDisplayItem(JobRecipe recipe, RecipeResult result, int quantity) {
        if (result == null || result.getItemId() == null) {
            return createInvalidRecipeItem(recipe, "Missing result");
        }
        ItemStack displayStack = createResultStack(result, Math.max(1, result.getAmount() * quantity));
        if (displayStack == null || displayStack.getType().isAir()) {
            return createInvalidRecipeItem(recipe, "Unknown result item: " + result.getItemId());
        }
        displayStack.setAmount(Math.max(1, Math.min(displayStack.getMaxStackSize(), result.getAmount() * quantity)));
        return displayStack;
    }

    private void updateCraftButton() {
        if (selectedRecipe == null) {
            setupCraftButton();
            return;
        }

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(selectedRecipe.getDisplayName()));
        lore.add(Component.empty());

        boolean canCraft = buildConsumptionPlan() != null;
        for (var ingredient : selectedRecipe.getIngredients()) {
            int required = ingredient.getAmount() * craftQuantity;
            int available = ingredient.isChoice() ? countChoiceItemsInCraftingSlots(ingredient) : countItemsInCraftingSlots(ingredient.getItemId());
            lore.add(Component.text(Math.min(available, required) + "/" + required + " ").append(ingredientName(ingredient))
                    .color(available >= required ? CraftingMenuStyle.GOOD_COLOR : CraftingMenuStyle.BAD_COLOR));
        }

        lore.add(Component.empty());
        if (canCraft) {
            lore.add(message("station.recipe.time", number(calculateTotalCraftingTime(selectedRecipe.getCraftingTime(), craftQuantity) / 20.0)));
        } else {
            lore.add(message("station.missing_ingredients").color(CraftingMenuStyle.BAD_COLOR));
        }
        inventory.setItem(CRAFT_BUTTON_SLOT, CraftingMenuStyle.icon(canCraft ? "craft" : "craft_off",
                message("station.craft", number(craftQuantity)), lore));
    }

    private int countItemsInCraftingSlots(String itemId) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null) continue;

            if (itemId.equals(HItemUtil.getItemId(item))) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private int countChoiceItemsInCraftingSlots(RecipeIngredient ingredient) {
        if (!ingredient.isChoice()) {
            return 0;
        }

        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null) continue;

            String itemId = HItemUtil.getItemId(item);
            if (itemId != null && ingredient.matches(itemId)) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private List<ItemStack> getIngredientsFromSlots() {
        IngredientAllocation allocation = buildIngredientAllocation();
        return allocation == null ? List.of() : allocation.selectedIngredients();
    }


    /**
     * Calculate total crafting time with diminishing returns for bulk crafting.
     * Uses a logarithmic scale to prevent excessive wait times.
     * Formula: baseTime * (1 + log2(quantity))
     * Examples:
     * - 1 item: 1.0x base time
     * - 5 items: ~3.3x base time (instead of 5x)
     * - 10 items: ~4.3x base time (instead of 10x)
     * - 20 items: ~5.4x base time (instead of 20x)
     */
    private int calculateTotalCraftingTime(int baseTime, int quantity) {
        double multiplier = quantity <= 1 ? 1 : 1.0 + (Math.log(quantity) / Math.log(2));
        return JobBoosts.craftingTime(player, selectedRecipe.getJobId(), (int) Math.ceil(baseTime * multiplier));
    }

    private void startCrafting() {
        if (!carriesOwnItems()) {
            return;
        }
        if (selectedRecipe == null || !canCraftQuantity()) {
            tell(NamedTextColor.RED, "station.missing_ingredients");
            return;
        }

        if (currentlyCrafting != null) {
            tell(NamedTextColor.RED, "station.busy");
            return;
        }

        // Calculate result BEFORE consuming ingredients (for dynamic recipes)
        List<ItemStack> ingredients = getIngredientsFromSlots();
        RecipeResult calculatedResult = selectedRecipe.calculateResult(ingredients);

        if (calculatedResult == null) {
            plugin.getLogger().warning("Recipe '" + selectedRecipe.getId() + "' has no result - check the recipe configuration (missing 'result' section or invalid resultType)");
            tell(NamedTextColor.RED, "station.recipe_error");
            return;
        }

        ItemStack sampleResult = createResultStack(calculatedResult, 1);
        if (sampleResult == null || sampleResult.getType().isAir()) {
            plugin.getLogger().warning("Recipe '" + selectedRecipe.getId() + "' result item '" + calculatedResult.getItemId() + "' cannot be created");
            tell(NamedTextColor.RED, "station.recipe_error");
            return;
        }

        // Consume ingredients for the total quantity
        if (!consumeIngredients()) {
            tell(NamedTextColor.RED, "station.missing_ingredients");
            return;
        }

        currentlyCrafting = selectedRecipe;
        craftingResult = calculatedResult; // Store the result for later use
        craftingProgress = 0;
        totalCraftingTime = calculateTotalCraftingTime(selectedRecipe.getCraftingTime(), craftQuantity);

        locked = true;
        tell(NamedTextColor.GREEN, "station.started", number(craftQuantity), Component.text(selectedRecipe.getDisplayName()));
        showForge();
        progressTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateCraftingProgress, 0L, 1L);
    }

    private ItemStack createResultStack(RecipeResult result, int amount) {
        if (result == null || result.getItemId() == null || result.getItemId().isBlank()) {
            return null;
        }
        String itemId = result.getItemId();
        int stackAmount = Math.max(1, amount);
        if (itemId.startsWith("minecraft:")) {
            Material material = HItemUtil.materialFromId(itemId);
            if (material != null && !material.isAir()) {
                return new ItemStack(material, stackAmount);
            }
        }

        var hItem = plugin.getLibrary().get(itemId);
        if (hItem != null) {
            HItemStack resultStack = hItem.createStack(stackAmount, result.getItemLevel(),
                    result.getSocketPattern(), result.getRarity());
            ItemStack stack = resultStack == null ? null : resultStack.getBukkitStack();
            if (stack != null && hItem.getItemModel() == null) {
                applyEffectiveItemModel(stack, hItem.getEffectiveItemModel());
            }
            return stack;
        }
        return HItemUtil.createItemStack(itemId, stackAmount);
    }

    private void applyEffectiveItemModel(ItemStack stack, Identifier modelKey) {
        NamespacedKey bukkitKey = NamespacedKey.fromString(modelKey.toString());
        if (bukkitKey != null) {
            stack.setData(DataComponentTypes.ITEM_MODEL, bukkitKey);
        }
    }

    private void showForge() {
        for (int slot : ACTUAL_RECIPE_SLOTS) {
            inventory.setItem(slot, null);
        }
        inventory.setItem(FORGE_SLOT, CraftingMenuStyle.picture("forge"));
        inventory.setItem(WORKPIECE_SLOT, CraftingMenuStyle.picture("billet"));
        refreshTitle();
        player.playSound(player.getLocation(), Sound.ITEM_FIRECHARGE_USE, 0.35f, 0.7f);
    }

    private void updateCraftingProgress() {
        if (craftingProgress % TICKS_PER_FRAME == 0) {
            showForgeFrame(craftingProgress / TICKS_PER_FRAME);
        }
        craftingProgress++;
        if (craftingProgress >= totalCraftingTime) {
            progressTask.cancel();
            progressTask = null;
            completeCrafting(currentlyCrafting);
        }
    }

    private void showForgeFrame(int frame) {
        int swing = frame % CraftingMenuStyle.SWING_FRAMES;
        setHammerFrame(swing);
        if (swing == CraftingMenuStyle.HIT_FRAME) {
            float pitch = 1.3f + ThreadLocalRandom.current().nextFloat() * 0.25f;
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.25f, pitch);
        }
        showHeat((double) craftingProgress / totalCraftingTime, (totalCraftingTime - craftingProgress + 19) / 20);
    }

    private void setHammerFrame(int frame) {
        inventory.setItem(HAMMER_SLOT, CraftingMenuStyle.withFrame(CraftingMenuStyle.picture("strike"), frame));
    }

    private void showHeat(double progress, int secondsLeft) {
        int step = Math.min(CraftingMenuStyle.HEAT_STEPS - 1, (int) (progress * CraftingMenuStyle.HEAT_STEPS));
        inventory.setItem(HEAT_SLOT, CraftingMenuStyle.withFrame(
                CraftingMenuStyle.icon("heat", message("station.time_left", number(secondsLeft))), step));
    }

    private boolean isOpen() {
        return player.getOpenInventory().getTopInventory().equals(inventory);
    }

    /** Uncovers the finished piece in a burst of sparks, then returns to the recipes. */
    private void playFinish(ItemStack finished) {
        if (!isOpen()) {
            return;
        }
        showHeat(1, 0);
        inventory.setItem(WORKPIECE_SLOT, finished);
        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.5f, 1.2f);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.2f);
        new BukkitRunnable() {
            private int frame = 0;

            @Override
            public void run() {
                if (!isOpen()) {
                    cancel();
                } else if (frame < CraftingMenuStyle.FINISH_FRAMES) {
                    setHammerFrame(CraftingMenuStyle.SWING_FRAMES + frame);
                } else if (frame == CraftingMenuStyle.FINISH_FRAMES) {
                    inventory.setItem(HAMMER_SLOT, null);
                } else if (frame > CraftingMenuStyle.FINISH_FRAMES + 6) {
                    cancel();
                    new CraftingStationGUI(plugin, player, currentPage, selectedRecipe.getId()).open();
                }
                frame++;
            }
        }.runTaskTimer(plugin, 0L, TICKS_PER_FRAME);
    }

    private boolean consumeIngredients() {
        Map<Integer, Integer> consumptionPlan = buildConsumptionPlan();
        if (consumptionPlan == null) {
            return false;
        }

        // All checks passed, actually consume the items from player inventory
        for (Map.Entry<Integer, Integer> entry : consumptionPlan.entrySet()) {
            int slot = entry.getKey();
            int amount = entry.getValue();

            ItemStack item = player.getInventory().getItem(slot);
            if (item != null) {
                ItemStack used = item.clone();
                used.setAmount(Math.min(item.getAmount(), amount));
                usedIngredients.add(used);
                if (item.getAmount() <= amount) {
                    player.getInventory().setItem(slot, null);
                } else {
                    item.setAmount(item.getAmount() - amount);
                }
            }
        }

        return true;
    }

    private Map<Integer, Integer> buildConsumptionPlan() {
        IngredientAllocation allocation = buildIngredientAllocation();
        return allocation == null ? null : allocation.consumeBySlot();
    }

    private IngredientAllocation buildIngredientAllocation() {
        if (selectedRecipe == null) {
            return null;
        }
        ItemStack[] contents = player.getInventory().getContents();
        Map<Integer, Integer> reservedBySlot = new HashMap<>();
        Map<Integer, Integer> consumeBySlot = new HashMap<>();
        List<ItemStack> selectedIngredients = new ArrayList<>();

        for (RecipeIngredient ingredient : selectedRecipe.getIngredients()) {
            int needed = ingredient.getAmount() * craftQuantity;
            int found = 0;

            for (int slot = 0; slot < contents.length && found < needed; slot++) {
                ItemStack item = contents[slot];
                if (item == null || item.getType().isAir()) {
                    continue;
                }
                String itemId = HItemUtil.getItemId(item);
                if (itemId == null || !ingredient.matches(itemId)) {
                    continue;
                }
                int alreadyReserved = reservedBySlot.getOrDefault(slot, 0);
                int available = item.getAmount() - alreadyReserved;
                if (available <= 0) {
                    continue;
                }
                int toUse = Math.min(available, needed - found);
                reservedBySlot.put(slot, alreadyReserved + toUse);
                ItemStack selected = item.clone();
                selected.setAmount(toUse);
                selectedIngredients.add(selected);
                if (ingredient.isConsumeOnCraft()) {
                    consumeBySlot.put(slot, consumeBySlot.getOrDefault(slot, 0) + toUse);
                }
                found += toUse;
            }

            if (found < needed) {
                return null;
            }
        }
        return new IngredientAllocation(consumeBySlot, selectedIngredients);
    }

    private record IngredientAllocation(Map<Integer, Integer> consumeBySlot, List<ItemStack> selectedIngredients) {
    }

    private void completeCrafting(JobRecipe recipe) {
        int completedQuantity = craftQuantity; // Store the quantity that was crafted
        RecipeResult result = craftingResult; // Use the stored result

        // The item can be gone after a reload during crafting. Closing gives the ingredients back.
        ItemStack sample = createResultStack(result, 1);
        if (sample == null || sample.getType().isAir()) {
            plugin.getLogger().warning("Recipe '" + recipe.getId() + "' result item '" + result.getItemId() + "' cannot be created any more");
            tell(NamedTextColor.RED, "station.recipe_error");
            currentlyCrafting = null;
            craftingResult = null;
            if (isOpen()) {
                player.closeInventory();
            } else {
                close();
            }
            return;
        }

        usedIngredients.clear();
        giveResult(result, result.getAmount() * completedQuantity);
        playFinish(createResultDisplayItem(recipe, result, completedQuantity));

        currentlyCrafting = null;
        craftingResult = null;
        craftingProgress = 0;
        totalCraftingTime = 0;

        JobCharacterBridgeUtil.getCharacterJobRecord(player).thenAccept(characterJob -> {
            if (characterJob == null) return;

            HCharacter character = characterJob.character();

            progressManager.getCraftCount(character.getCharacterID(), recipe.getId())
                    .thenCompose(craftCount -> {
                        // Calculate XP for the total quantity crafted
                        long recipeXp = IntStream.range(0, completedQuantity).mapToLong(i -> recipe.calculateExperience(craftCount + i)).sum();

                        // Record the craft count increase
                        return progressManager.recordCraftMultiple(character.getCharacterID(), recipe.getId(), completedQuantity)
                                .thenApply(newCount -> recipeXp);
                    })
                    .thenAccept(recipeXp -> {
                        // Granting reads the player and tells Hecate, which only the main thread may do
                        runSync(() -> {
                            long totalXp = JobCharacterBridgeUtil.grantJobExperience(characterJob, recipeXp);
                            tell(NamedTextColor.GREEN, "station.finished", number(completedQuantity),
                                    Component.text(recipe.getDisplayName()), number(totalXp));
                            // Call event
                            new HJobCraftItemEvent(player, recipe, result.getItemId(), completedQuantity).callEvent();
                        });
                    });
        });
    }

    private void giveResult(RecipeResult result, int amount) {
        while (amount > 0) {
            ItemStack stack = createResultStack(result, Math.min(amount, 64));
            if (stack == null || stack.getType().isAir()) {
                return;
            }
            stack.setAmount(Math.min(amount, stack.getMaxStackSize()));
            amount -= stack.getAmount();
            CraftingMenuStyle.give(player, stack);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().equals(inventory)) {
            close();
        }
    }

    /** Stops crafting and gives back the ingredients of an unfinished piece. */
    public void close() {
        if (progressTask != null) {
            progressTask.cancel();
            progressTask = null;
        }
        if (ingredientTask != null) {
            ingredientTask.cancel();
            ingredientTask = null;
        }
        HandlerList.unregisterAll(this);
        if (usedIngredients.isEmpty()) {
            return;
        }
        List<ItemStack> returned = List.copyOf(usedIngredients);
        usedIngredients.clear();
        returned.forEach(item -> CraftingMenuStyle.give(player, item));
        tell(NamedTextColor.YELLOW, "station.interrupted");
    }

    private boolean isRecipeSlot(int slot) {
        for (int recipeSlot : ACTUAL_RECIPE_SLOTS) {
            if (slot == recipeSlot) {
                return true;
            }
        }
        return false;
    }

    public void open() {
        if (!carriesOwnItems()) {
            close();
            return;
        }
        player.openInventory(inventory);
        if (isOpen()) {
            ingredientTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshIngredients, 5L, 5L);
        } else {
            // Something refused the window, so no close event will ever unregister this menu
            close();
        }
    }

    /** Combat mode and arenas put copies into the inventory. Ingredients taken from those would still be there afterwards. */
    private boolean carriesOwnItems() {
        if (CharacterInventory.isReal(player)) {
            return true;
        }
        player.sendMessage(MenuStyle.message(player, "menu.not_own_items").color(MenuStyle.BAD_COLOR));
        return false;
    }

    /** Items can also arrive while the menu is open, for example by picking them up. */
    private void refreshIngredients() {
        if (locked || selectedRecipe == null) {
            return;
        }
        int ingredients = Arrays.hashCode(player.getInventory().getContents());
        if (ingredients != shownIngredients) {
            shownIngredients = ingredients;
            updateResultDisplay();
            updateCraftButton();
        }
    }

    private void runSync(Runnable runnable) {
        if (Bukkit.isPrimaryThread()) {
            runnable.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, runnable);
        }
    }

    private void refreshTitle() {
        Component text = message("station.title");
        int selectedSlot = -1;
        if (selectedRecipe != null) {
            Component name = Component.text(selectedRecipe.getDisplayName());
            text = locked ? message("station.crafting", name) : name;
            int index = availableRecipes.indexOf(selectedRecipe) - currentPage * RECIPES_PER_PAGE;
            if (!locked && index >= 0 && index < ACTUAL_RECIPE_SLOTS.length) {
                selectedSlot = ACTUAL_RECIPE_SLOTS[index];
            }
        }
        Component title = CraftingMenuStyle.stationTitle(text, selectedSlot);
        if (title.equals(shownTitle) || !isOpen()) {
            return;
        }
        shownTitle = title;
        // The client clears the window when its title changes
        GUIUtils.updateTitle(player, title);
        player.updateInventory();
    }
}
