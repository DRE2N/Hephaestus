package de.erethon.hephaestus;

import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.hecate.Hecate;
import de.erethon.hephaestus.crafting.OwnResults;
import de.erethon.hephaestus.items.ItemUpdates;
import de.erethon.hephaestus.items.Materials;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.menu.PendingTrades;
import de.erethon.hephaestus.refining.Refining;
import de.erethon.hephaestus.refining.RefiningMenu;
import de.erethon.hephaestus.repair.Repairs;
import de.erethon.hephaestus.repair.WearListener;
import de.erethon.hephaestus.supplies.Supplies;
import de.erethon.hephaestus.auctionhouse.AuctionHouseDatabaseManager;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.commands.AuctionHouseCommand;
import de.erethon.hephaestus.blocks.HBlockLibrary;
import de.erethon.hephaestus.accessories.Accessories;
import de.erethon.hephaestus.cosmetics.CosmeticWardrobe;
import de.erethon.hephaestus.crafting.VanillaRecipeManager;
import de.erethon.hephaestus.integration.qxl.HephaestusQXLIntegration;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemLibrary;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.sets.HEquipmentManager;
import de.erethon.hephaestus.jobs.JobDatabaseManager;
import de.erethon.hephaestus.jobs.JobManager;
import de.erethon.hephaestus.jobs.commands.JobCommand;
import de.erethon.hephaestus.jobs.crafting.RecipeManager;
import de.erethon.hephaestus.jobs.crafting.gui.CraftingStationGUI;
import de.erethon.hephaestus.jobs.crafting.gui.RecipeDiscoveryGUI;
import de.erethon.hephaestus.jobs.crafting.PlayerCraftingProgress;
import de.erethon.hephaestus.jobs.crafting.commands.CraftingCommand;
import de.erethon.hephaestus.listeners.CombatModeCommand;
import de.erethon.hephaestus.listeners.CraftingListener;
import de.erethon.hephaestus.listeners.EquipmentListener;
import de.erethon.hephaestus.listeners.HListener;
import de.erethon.hephaestus.listeners.ItemInteractionOverrideListener;
import de.erethon.hephaestus.listeners.StarterGearListener;
import de.erethon.hephaestus.shops.ShopDatabaseManager;
import de.erethon.hephaestus.shops.ShopManager;
import de.erethon.hephaestus.shops.commands.ShopCommand;
import de.erethon.hephaestus.testgear.TestGear;
import de.erethon.hephaestus.tooltip.TooltipListener;
import de.erethon.hephaestus.translations.TranslationManager;
import de.erethon.hephaestus.web.WebAuctionHouseServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class Hephaestus extends JavaPlugin {

    public static Hephaestus INSTANCE;

    private final HItemLibrary itemLibrary;
    private final HBlockLibrary blockLibrary = new HBlockLibrary();
    private HEquipmentManager equipmentManager;
    private JobManager jobManager;
    private JobDatabaseManager jobDatabaseManager;
    private AuctionHouseDatabaseManager auctionHouseDatabaseManager;
    private AuctionHouseManager auctionHouseManager;
    private ShopDatabaseManager shopDatabaseManager;
    private ShopManager shopManager;
    private RecipeManager recipeManager;
    private PlayerCraftingProgress playerCraftingProgress;
    private TranslationManager translationManager;
    private VanillaRecipeManager vanillaRecipeManager;
    private WebAuctionHouseServer webAuctionHouseServer;
    private CosmeticWardrobe cosmeticWardrobe;
    private Accessories accessories;
    private TooltipListener tooltips;
    private final Refining refining = new Refining(this);
    private final Repairs repairs = new Repairs(this);
    private ItemUpdates itemUpdates;
    private ItemInteractionOverrideListener interactionOverrides;
    private Supplies supplies;
    private PendingTrades pendingTrades;

    public Hephaestus(HItemLibrary itemLibrary) {
        super();
        this.itemLibrary = itemLibrary;
        INSTANCE = this;
    }

    // Utility methods for quick access to the item library
    public static HItemStack getStack(ItemStack stack) {
        return INSTANCE.getLibrary().get(stack);
    }

    public static HItemStack getStack(org.bukkit.inventory.ItemStack stack) {
        return INSTANCE.getLibrary().get(stack);
    }

    /** The kind of item. Much cheaper than {@link #getStack}, which rebuilds the whole stack. */
    public static HItem getItem(ItemStack stack) {
        return INSTANCE.getLibrary().getItem(stack);
    }

    /** The kind of item. Much cheaper than {@link #getStack}, which rebuilds the whole stack. */
    public static HItem getItem(org.bukkit.inventory.ItemStack stack) {
        return INSTANCE.getLibrary().getItem(stack);
    }

    public static HItem getItem(NamespacedKey key) {
        return INSTANCE.getLibrary().get(key);
    }

    public static HItem getItem(String key) {
        return INSTANCE.getLibrary().get(key);
    }

    public static HItem registerNewFromBukkit(String key, Material material) {
        return registerNewFromBukkit(key, new org.bukkit.inventory.ItemStack(material));
    }

    public static HItem registerNewFromBukkit(String key, org.bukkit.inventory.ItemStack stack) {
        return INSTANCE.getLibrary().register(org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack), Identifier.parse(key));
    }

    @Override
    public void onEnable() {
        pendingTrades = new PendingTrades(getLogger(), this::runLater);

        // Initialize translation system first
        translationManager = new TranslationManager(this);
        translationManager.initialize();

        refining.reload();
        repairs.reload();
        Materials.reload(this);

        // Initialize database and job system
        initializeJobSystem();

        // Initialize auction house system
        initializeAuctionHouse();

        HListener itemListener = new HListener(this);
        EquipmentListener equipmentListener = new EquipmentListener();
        Bukkit.getPluginManager().registerEvents(itemListener, this);
        Bukkit.getPluginManager().registerEvents(blockLibrary, this);
        Bukkit.getPluginManager().registerEvents(equipmentListener, this);
        Bukkit.getCommandMap().register("hephaestus", new CombatModeCommand(equipmentListener));
        Bukkit.getPluginManager().registerEvents(new StarterGearListener(this), this);
        itemLibrary.load();
        blockLibrary.loadSilkDrops(this);

        // Always check for and register missing vanilla items
        generateDefaultItems();
        if (auctionHouseManager != null) {
            auctionHouseManager.sortGear();
        }

        try {
            cosmeticWardrobe = new CosmeticWardrobe(this);
            cosmeticWardrobe.enable();
        } catch (IOException | InvalidConfigurationException exception) {
            getLogger().log(Level.SEVERE, "Could not load the wardrobe", exception);
        }

        tooltips = new TooltipListener(this);
        tooltips.enable();

        accessories = new Accessories(this);
        accessories.enable();
        new TestGear(this).enable();

        supplies = new Supplies(this);
        supplies.enable();

        interactionOverrides = new ItemInteractionOverrideListener(this);
        Bukkit.getPluginManager().registerEvents(interactionOverrides, this);
        interactionOverrides.registerSmeltingRecipes();
        OwnResults.replace();
        Bukkit.getPluginManager().registerEvents(new WearListener(this), this);

        // Initialize shop system AFTER items are loaded
        initializeShops();

        initializeWebServer();

        // Initialize vanilla crafting system
        File vanillaRecipesFile = new File(getDataFolder(), "vanilla_recipes.yml");
        vanillaRecipeManager = new VanillaRecipeManager(this, vanillaRecipesFile);
        Bukkit.getPluginManager().registerEvents(new CraftingListener(this, vanillaRecipeManager), this);

        itemUpdates = new ItemUpdates(this);
        itemUpdates.enable();
        logMissingItems();

        // let's hope Spellbook is ready here. We have to test this.
        File equipmentFile = new File(getDataFolder(), "equipment.yml");
        equipmentManager = new HEquipmentManager(equipmentFile);
        JobCommand jobCommand = new JobCommand("job");
        Bukkit.getCommandMap().register("jobsxl", jobCommand);

        // Register crafting command
        CraftingCommand craftingCommand = new CraftingCommand("craft");
        Bukkit.getCommandMap().register("jcrafting", craftingCommand);

        registerQuestsXLComponents();
    }

    @Override
    public void onDisable() {
        // First what can still ask the databases for something, last the databases
        if (webAuctionHouseServer != null) {
            webAuctionHouseServer.stop();
        }
        closeMenus();
        if (pendingTrades != null) {
            // Players are still online and Hecate saves them after this
            pendingTrades.finish(10, TimeUnit.SECONDS);
        }
        if (cosmeticWardrobe != null) {
            cosmeticWardrobe.close();
        }
        if (tooltips != null) {
            tooltips.close();
        }
        if (supplies != null) {
            supplies.close();
        }
        if (accessories != null) {
            accessories.close();
        }
        if (translationManager != null) {
            translationManager.close();
        }
        itemLibrary.save();
        if (jobDatabaseManager != null) {
            jobDatabaseManager.close();
        }
        if (auctionHouseDatabaseManager != null) {
            auctionHouseDatabaseManager.close();
        }
        if (shopDatabaseManager != null) {
            shopDatabaseManager.close();
        }
    }

    /** The plugin no longer receives close events while it shuts down. */
    private void closeMenus() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            InventoryHolder menu = player.getOpenInventory().getTopInventory().getHolder(false);
            if (menu instanceof CraftingStationGUI station) {
                station.close();
            } else if (menu instanceof RecipeDiscoveryGUI discovery) {
                discovery.close();
            } else if (menu instanceof PaintedMenu) {
                if (menu instanceof RefiningMenu refining) {
                    refining.giveBack();
                }
                // Trades that end now must not lead to another window
                player.closeInventory();
            }
        }
    }

    /** @return false if the server stops and runs nothing anymore */
    private boolean runLater(Runnable task) {
        if (!isEnabled()) {
            return false;
        }
        try {
            Bukkit.getScheduler().runTask(this, task);
            return true;
        } catch (IllegalPluginAccessException disabledMeanwhile) {
            return false;
        }
    }

    public PendingTrades getPendingTrades() {
        return pendingTrades;
    }

    private void initializeJobSystem() {
        try {

            YamlConfiguration env = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            try {
                BedrockDBConnection connection = new BedrockDBConnection(env.getString("dbUrl"),
                        env.getString("dbUser"),
                        env.getString("dbPassword"),
                        "org.postgresql.ds.PGSimpleDataSource", JobDatabaseManager.CONNECTIONS, 1);
                jobDatabaseManager = new JobDatabaseManager(connection);
            }
            catch (Exception e) {
                Hephaestus.log("Failed to connect to database. Hecate will not work.");
                e.printStackTrace();
                return;
            }

            File jobsFile = new File(getDataFolder(), "jobs.yml");
            jobManager = new JobManager(jobDatabaseManager, jobsFile);

            // Initialize crafting system
            File recipesDirectory = new File(getDataFolder(), "recipes");
            recipeManager = new RecipeManager(recipesDirectory);
            playerCraftingProgress = new PlayerCraftingProgress(jobDatabaseManager);

            getLogger().info("Job system initialized successfully");
            getLogger().info("Crafting system initialized successfully");
        } catch (Exception e) {
            getLogger().severe("Failed to initialize job system: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /** Everything that depends on the item files starts over. Players get their changed items in the next ticks. */
    public void itemsReloaded() {
        if (itemUpdates == null) {
            return;
        }
        runLater(() -> {
            refining.reload();
            repairs.reload();
            Materials.reload(this);
            if (recipeManager != null) {
                recipeManager.reloadRecipes();
            }
            registerRecipes();
            itemUpdates.checkEveryone();
            logMissingItems();
        });
    }

    /** Also needed after the server loaded its data packs again, as that forgets all changes. */
    public void registerRecipes() {
        interactionOverrides.registerSmeltingRecipes();
        vanillaRecipeManager.reload();
        OwnResults.replace();
    }

    /** What the configs ask players for, but no file defines. Nothing is taken for it. */
    private void logMissingItems() {
        Set<String> needed = new TreeSet<>(refining.config().shards().values());
        needed.addAll(refining.config().materials().values());
        needed.addAll(Materials.current().replace().values());
        needed.removeIf(id -> itemLibrary.get(id) != null);
        if (!needed.isEmpty()) {
            getLogger().warning("These items are needed, but do not exist: " + String.join(", ", needed));
        }
    }

    public Repairs getRepairs() {
        return repairs;
    }

    public Refining getRefining() {
        return refining;
    }

    public Accessories getAccessories() {
        return accessories;
    }

    public HItemLibrary getLibrary() {
        return itemLibrary;
    }

    public CosmeticWardrobe getCosmeticWardrobe() {
        return cosmeticWardrobe;
    }

    public HBlockLibrary getBlockLibrary() {
        return blockLibrary;
    }

    public HEquipmentManager getEquipmentManager() {
        return equipmentManager;
    }

    public void registerTranslation(String key, Locale locale, String translation) {
        if (translation == null) {
            return;
        }
        translationManager.registerTranslation(key, locale, translation);
    }

    private void generateDefaultItems() {
        getLogger().info("Checking for missing vanilla items...");
        int newCount = 0;
        int totalCount = 0;
        for (Item item : BuiltInRegistries.ITEM.stream().toList()) {
            totalCount++;
            Identifier itemKey = BuiltInRegistries.ITEM.getKey(item);
            // Only register items that don't already exist
            if (itemLibrary.get(itemKey) == null) {
                itemLibrary.register(new ItemStack(item), itemKey);
                getLogger().info("Registered new vanilla item: " + itemKey);
                newCount++;
            }
        }
        if (newCount > 0) {
            getLogger().info("Registered " + newCount + " new vanilla items out of " + totalCount + " total.");
            itemLibrary.save();
        } else {
            getLogger().info("All " + totalCount + " vanilla items are already registered.");
        }
    }

    private void initializeAuctionHouse() {
        try {
            YamlConfiguration env = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            try {
                BedrockDBConnection connection = new BedrockDBConnection(env.getString("dbUrl"),
                        env.getString("dbUser"),
                        env.getString("dbPassword"),
                        "org.postgresql.ds.PGSimpleDataSource", AuctionHouseDatabaseManager.CONNECTIONS, 1);
                auctionHouseDatabaseManager = new AuctionHouseDatabaseManager(connection);
            } catch (Exception e) {
                getLogger().severe("Failed to connect to database for auction house: " + e.getMessage());
                e.printStackTrace();
                return;
            }

            auctionHouseManager = new AuctionHouseManager(this, auctionHouseDatabaseManager);

            // Register auction house command
            AuctionHouseCommand ahCommand = new AuctionHouseCommand(this, auctionHouseManager);
            Bukkit.getCommandMap().register("hephaestus", ahCommand);

            getLogger().info("Auction house system initialized successfully");
        } catch (Exception e) {
            getLogger().severe("Failed to initialize auction house: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void initializeShops() {
        try {
            YamlConfiguration env = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            try {
                BedrockDBConnection connection = new BedrockDBConnection(env.getString("dbUrl"),
                        env.getString("dbUser"),
                        env.getString("dbPassword"),
                        "org.postgresql.ds.PGSimpleDataSource", ShopDatabaseManager.CONNECTIONS, 1);
                shopDatabaseManager = new ShopDatabaseManager(connection);
            } catch (Exception e) {
                getLogger().severe("Failed to connect to database for shops: " + e.getMessage());
                e.printStackTrace();
                return;
            }

            File shopsDirectory = new File(getDataFolder(), "shops");
            shopManager = new ShopManager(this, shopDatabaseManager, shopsDirectory);

            // Register shop command
            ShopCommand shopCommand = new ShopCommand("shop");
            Bukkit.getCommandMap().register("hephaestus", shopCommand);

            getLogger().info("Shop system initialized successfully");
        } catch (Exception e) {
            getLogger().severe("Failed to initialize shop system: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void initializeWebServer() {
        try {
            YamlConfiguration env = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            if (!env.getBoolean("webAuctionHouseEnabled", true)) {
                getLogger().info("Web auction house is disabled.");
                return;
            }
            if (de.erethon.hecate.Hecate.getInstance() == null
                    || de.erethon.hecate.Hecate.getInstance().getWebAccountService() == null
                    || de.erethon.hecate.Hecate.getInstance().getWebInventoryService() == null) {
                getLogger().warning("Web auction house is unavailable because Hecate web services are not ready.");
                return;
            }
            String host = env.getString("webAuctionHouseHost", "0.0.0.0");
            int port = env.getInt("webAuctionHousePort", 8080);
            webAuctionHouseServer = new WebAuctionHouseServer(this, env);
            webAuctionHouseServer.start(host, port);
        } catch (Exception e) {
            getLogger().severe("Failed to initialize web auction house: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void registerQuestsXLComponents() {
        if (!Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            return;
        }
        try {
            HephaestusQXLIntegration.register();
            getLogger().info("Registered Hephaestus components for QuestsXL.");
        } catch (Throwable throwable) {
            getLogger().warning("Failed to register QuestsXL components: " + throwable.getMessage());
        }
    }

    public JobManager getJobManager() {
        return jobManager;
    }

    public JobDatabaseManager getJobDatabaseManager() {
        return jobDatabaseManager;
    }

    public AuctionHouseDatabaseManager getAuctionHouseDatabaseManager() {
        return auctionHouseDatabaseManager;
    }

    public AuctionHouseManager getAuctionHouseManager() {
        return auctionHouseManager;
    }

    public ShopDatabaseManager getShopDatabaseManager() {
        return shopDatabaseManager;
    }

    public ShopManager getShopManager() {
        return shopManager;
    }

    public RecipeManager getRecipeManager() {
        return recipeManager;
    }

    public PlayerCraftingProgress getPlayerCraftingProgress() {
        return playerCraftingProgress;
    }

    public TranslationManager getTranslationManager() {
        return translationManager;
    }

    public VanillaRecipeManager getVanillaRecipeManager() {
        return vanillaRecipeManager;
    }

    public static void log(String message) {
        INSTANCE.getLogger().info(message);
    }
}
