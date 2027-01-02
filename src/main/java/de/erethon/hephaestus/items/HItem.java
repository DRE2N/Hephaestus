package de.erethon.hephaestus.items;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.interactions.HItemDropAction;
import de.erethon.hephaestus.items.interactions.HItemEquipAction;
import de.erethon.hephaestus.items.interactions.HItemInteractAction;
import de.erethon.hephaestus.items.interactions.HItemUnequipAction;
import de.erethon.hephaestus.items.interactions.ItemInteractionSettings;
import de.erethon.hephaestus.items.orbs.OrbColor;
import de.erethon.hephaestus.utils.HRandom;
import de.erethon.spellbook.api.SpellData;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.CustomData;
import de.erethon.hephaestus.supplies.ItemBonus;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftRegistry;
import org.bukkit.craftbukkit.CraftSound;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

public class HItem {

    private final Hephaestus plugin = Hephaestus.INSTANCE;
    private final HItemLibrary library = plugin.getLibrary();

    // Basics
    private final File file;
    private Identifier key;
    private Item baseItem;
    private DataComponentPatch patch;
    private BlockData blockData = null;
    private SoundEvent placementSound = null;
    private final Set<String> allowedUpgrades = new HashSet<>();
    private final Set<String> tags = new HashSet<>();
    // Model
    private Identifier itemModel = null;
    // Orb system
    private final List<OrbColor> socketColors = new ArrayList<>();
    private OrbColor orbColor = null; // if this item is an orb itself
    private String grantedUpgradeId = null; // upgrade granted when inserted

    // Base attributes (especially for armor) - supports level-based random ranges
    // Map: attributeKey -> level -> (range -> weight)
    private final Map<String, Map<Integer, Map<double[], Integer>>> baseAttributeDefinitions = new HashMap<>();

    // Bonus for a while when it is used, and what it is worth for the war chest
    private ItemBonus bonus = null;
    private int warSupplies = 0;

    // Blocks
    private float breakSpeedModifier = 1.0f;
    private final List<BlockDropEntry> blockDropEntries = new ArrayList<>();

    // Randomization
    private Map<Integer, Integer> levelWeights = new HashMap<>();
    private Map<Integer, Map<String, Integer>> rarityWeights = new HashMap<>();
    private Map<Integer, Map<Integer, Integer>> slotWeights = new HashMap<>();
    private Map<HRarity, Map<Integer, Map<String, Integer>>> socketPatternWeights = new HashMap<>();

    // Interactions
    private final Set<HItemInteractAction> interactActions = new HashSet<>();
    private final Set<HItemEquipAction> equipActions = new HashSet<>();
    private final Set<HItemUnequipAction> unequipActions = new HashSet<>();
    private final Set<HItemDropAction> dropActions = new HashSet<>();
    private ItemInteractionSettings interactionSettings = new ItemInteractionSettings(null, null);

    // Spells (mostly used for Jobs right now)
    private final Set<SpellData> rightClickSpells = new HashSet<>();

    /** Only kept while the item still has to be saved. */
    private YamlConfiguration config = null;
    private boolean needsSave;
    private boolean namesSpells;
    private boolean patchUnreadable;
    /** Changes with the content of the file, so stacks can tell whether they are up to date. */
    private int version;

    public HItem(File file) {
        this(file, YamlConfiguration.loadConfiguration(file));
    }

    /** @param content what is in the file */
    HItem(File file, YamlConfiguration content) {
        this.file = file;
        config = content;
        load();
    }

    public HItem(Identifier key, File file) {
        this.file = file;
    }

    public HItem(Identifier key, Item baseItem, DataComponentPatch patch) {
        this.key = key;
        this.baseItem = baseItem;
        this.patch = sanitizePatch(patch == null ? DataComponentPatch.EMPTY : patch);
        this.file = null;
        needsSave = true;
    }

    int getVersion() {
        return version;
    }

    void setVersion(int version) {
        this.version = version;
    }

    public void registerInteractAction(HItemInteractAction action) {
        interactActions.add(action);
    }

    public void registerEquipAction(HItemEquipAction action) {
        equipActions.add(action);
    }

    public void registerUnequipAction(HItemUnequipAction action) {
        unequipActions.add(action);
    }

    public void registerDropAction(HItemDropAction action) {
        dropActions.add(action);
    }

    public boolean hasInteractActions() {
        return !interactActions.isEmpty();
    }

    public boolean hasEquipActions() {
        return !equipActions.isEmpty();
    }

    public boolean hasUnequipActions() {
        return !unequipActions.isEmpty();
    }

    public boolean hasDropActions() {
        return !dropActions.isEmpty();
    }

    public boolean hasRightClickSpells() {
        return !rightClickSpells.isEmpty();
    }

    public void runInteractActions(HItemStack stack, PlayerInteractEvent event) {
        interactActions.forEach(action -> action.onInteract(stack, event));
    }

    public void runEquipActions(HItemStack stack, PlayerArmorChangeEvent event) {
        equipActions.forEach(action -> action.onEquip(stack, event));
    }

    public void runUnequipActions(HItemStack stack, PlayerArmorChangeEvent event) {
        unequipActions.forEach(action -> action.onUnequip(stack, event));
    }

    public void runDropActions(HItemStack stack, EntityDropItemEvent event) {
        dropActions.forEach(action -> action.onDrop(stack, event));
    }

    public void runRightClickSpells(Player caster, HItemStack stack) {
        rightClickSpells.forEach(spell -> spell.getActiveSpell(caster).ready());
    }

    /**
     * Rolls a random item stack of this item, using the configured level weights and rarity weights.
     * The level is determined by the level weights, and the rarity is determined by the rarity weights for that level.
     * The socket pattern is also applied based on the rarity and level.
     * @return a new HItemStack with random properties based on this item
     */
    public HItemStack rollRandomStack() {
        return rollRandomStack(0, 1);
    }

    /**
     * Rolls a random item stack of this item, using the configured level weights and rarity weights.
     * The level is determined by the level weights, and the rarity is determined by the rarity weights for that level.
     * The socket pattern is also applied based on the rarity and level.
     * @param minLevel the minimum level to roll, used to ensure the item is at least this level
     * @param maxLevel the maximum level to roll, used to ensure the item is at most this level
     * @return a new HItemStack with random properties based on this item
     */
    public HItemStack rollRandomStack(int minLevel, int maxLevel) {
        HItemStack hStack = new HItemStack(this); // visuals now auto-init
        int level = 0;
        if (levelWeights != null && !levelWeights.isEmpty()) {
            level = selectRandomLevel(levelWeights, minLevel, maxLevel);
            hStack.setItemLevel(level);
        }
        // Find rarity weights for this level or nearest lower level
        Map<String, Integer> rarityWeightsForLevel = rarityWeights.get(level);
        if (rarityWeightsForLevel == null && !rarityWeights.isEmpty()) {
            int best = Integer.MIN_VALUE;
            for (Integer defined : rarityWeights.keySet()) {
                if (defined <= level && defined > best) best = defined;
            }
            if (best != Integer.MIN_VALUE) {
                rarityWeightsForLevel = rarityWeights.get(best);
            }
        }
        if (rarityWeightsForLevel != null && !rarityWeightsForLevel.isEmpty()) {
            hStack.setRarity(HRarity.valueOf(HRandom.selectWeightedRandomValue(rarityWeightsForLevel).toUpperCase(Locale.ROOT)));
        }
        // Find slot weights for this level or nearest lower level
        Map<Integer, Integer> slotWeightsForLevel = slotWeights.get(level);
        if (slotWeightsForLevel == null && !slotWeights.isEmpty()) {
            int best = Integer.MIN_VALUE;
            for (Integer defined : slotWeights.keySet()) {
                if (defined <= level && defined > best) best = defined;
            }
            if (best != Integer.MIN_VALUE) {
                slotWeightsForLevel = slotWeights.get(best);
            }
        }
        if (slotWeightsForLevel != null && !slotWeightsForLevel.isEmpty()) {
            Object slotsObj = HRandom.selectWeightedRandomValue(slotWeightsForLevel);
            int slots = slotsObj instanceof Number ? ((Number) slotsObj).intValue() : 0;
            hStack.setMaxUpgrades(slots);
        }
        applyRandomSocketPattern(hStack, level);
        hStack.updateVisuals();
        return hStack;
    }

    /**
     * Creates a new item stack of this item with the default amount of 1.
     * @return a new HItemStack with the default amount
     */
    public HItemStack createStack() {
        return createStack(1);
    }

    /**
     * Creates a new item stack of this item with the given amount.
     * @param amount the amount of items in the stack
     * @return a new HItemStack with the given amount
     */
    public HItemStack createStack(int amount) {
        return createStack(amount, 0);
    }

    /**
     * Creates a new item stack of this item with the given amount and level.
     * @param amount the amount of items in the stack
     * @param level the item level, used for randomization and rarity
     * @return a new HItemStack with the given parameters
     */
    public HItemStack createStack(int amount, int level) {
        return createStack(amount, level, null);
    }

    /**
     * Creates a new item stack of this item with the given parameters.
     * @param amount the amount of items in the stack
     * @param level the item level, used for randomization and rarity
     * @param socketPattern the socket pattern to apply, or null for no sockets.
     *                      Pattern: "RGB" for 3 sockets, "RRGGBB" for 6 sockets, etc.
     *                      R for red, G for green, B for blue, P for prismatic (any color)
     * @return a new HItemStack with the given parameters
     */
    public HItemStack createStack(int amount, int level, String socketPattern) {
        return createStack(amount, level, socketPattern, HRarity.COMMON);
    }

    /**
     * Creates a new item stack of this item with the given parameters.
     * @param amount the amount of items in the stack
     * @param level the item level, used for randomization and rarity
     * @param socketPattern the socket pattern to apply, or null for no sockets.
     *                      Pattern: "RGB" for 3 sockets, "RRGGBB" for 6 sockets, etc.
     *                      R for red, G for green, B for blue, P for prismatic (any color)
     * @param rarity the rarity of the item, used for randomization and socket patterns.
     * @return a new HItemStack with the given parameters
     */
    public HItemStack createStack(int amount, int level, String socketPattern, HRarity rarity) {
        HItemStack hStack = new HItemStack(this);
        hStack.update();
        hStack.setItemLevel(level);
        hStack.setRarity(rarity);
        if (socketPattern != null) {
            if (!socketPattern.isBlank()) {
                hStack.applySocketPattern(socketPattern);
                hStack.setMaxUpgrades(hStack.getSockets().size());
            }
        } else {
            applyRandomSocketPattern(hStack, level);
        }
        hStack.getVanillaStack().setCount(amount);
        hStack.updateVisuals();
        return hStack;
    }

    static int selectRandomLevel(Map<Integer, Integer> weights, int minLevel, int maxLevel) {
        if (minLevel > maxLevel) {
            throw new IllegalArgumentException("Minimum item level cannot exceed maximum item level");
        }
        // Callers use equal bounds when the source already owns a concrete level (for example an
        // Aether mob drop). That exact level remains authoritative even when the item's weight table
        // only defines milestone levels; rarity, sockets and attributes can use their lower fallback.
        if (minLevel == maxLevel) {
            return minLevel;
        }
        return HRandom.selectWeightedRandomValue(weights, minLevel, maxLevel);
    }

    /**
     * Gets the original file this item was loaded from.
     * This is used to preserve the folder structure when saving items.
     * @return the File this item was loaded from, or null if created programmatically
     */
    public @Nullable File getOriginalFile() {
        return file;
    }

    /**
     * Gets the NMS key of this item, which is a unique identifier in the format namespace:path.
     * @return the Identifier key of this item
     */
    public Identifier getKey() {
        return key;
    }

    /**
     * Gets the Bukkit NamespacedKey of this item, which is used for Bukkit APIs.
     * This is a conversion from the NMS Identifier to the Bukkit format.
     * @return the NamespacedKey of this item
     */
    public NamespacedKey getBukkitKey() {
        return new NamespacedKey(key.getNamespace(), key.getPath());
    }

    /**
     * Gets the NMS base item this custom item is based on.
     * This is a vanilla item, and the custom item will have additional properties or modifications.
     * @return the base Item of this custom item
     */
    public Item getBaseItem() {
        return baseItem;
    }

    /**
     * Gets the block data for this item, if it has a block state (e.g. placeable items).
     * This is used to determine how the item behaves when placed in the world.
     * @return the BlockData of this item, or null if it does not have a block state
     */
    public @Nullable BlockData getBlockData() {
        return blockData;
    }

    /**
     * Sets the block data for this item, registering it in the block library.
     * This is used to define how the item behaves when placed in the world.
     * This will turn the item into a placeable item with a block state.
     * @param blockData the BlockData to set for this item
     */
    public void setBlockData(BlockData blockData) {
        this.blockData = blockData;
        needsSave = true;
        plugin.getBlockLibrary().register(this, blockData);
    }

    /**
     * Gets the modifier for the break speed of blocks when this item is used.
     * This is a multiplier applied to the break speed, where 1.0 is normal speed.
     * Only applies to items with a block state
     * @return the break speed modifier
     */
    public float getBreakSpeedModifier() {
        return breakSpeedModifier;
    }

    /**
     * Gets the block drops defined for this item when it is used to break blocks.
     * This is a list of BlockDropEntry objects that define item drops with configurable conditions.
     * @return a list of BlockDropEntry objects
     */
    public List<BlockDropEntry> getBlockDropEntries() {
        return blockDropEntries;
    }

    /**
     * Evaluates what items should drop when this block is broken with a specific tool.
     * This method checks the tool's tags against the required tool tags for each drop entry.
     *
     * @param toolTags the tags of the tool used to break the block
     * @return a list of BlockDropEntry objects that match the tool requirements
     */
    public List<BlockDropEntry> getApplicableDrops(Set<String> toolTags) {
        return blockDropEntries.stream()
                .filter(entry -> {
                    if (entry.requiredToolTags().isEmpty()) {
                        return true;
                    }
                    if (toolTags == null || toolTags.isEmpty()) {
                        return false;
                    }
                    return toolTags.stream().anyMatch(entry.requiredToolTags()::contains);
                })
                .toList();
    }

    /**
     * Convenience method to get applicable drops for a tool item.
     *
     * @param toolItem the HItem representing the tool used to break the block
     * @return a list of BlockDropEntry objects that match the tool requirements
     */
    public List<BlockDropEntry> getApplicableDrops(HItem toolItem) {
        return getApplicableDrops(toolItem.getTags());
    }

    /**
     * Gets the colors of the orb sockets on this item.
     * If this item is an orb item, it will return the color of the orb itself.
     * If this item has no sockets, it will return an empty list.
     * @return a list of OrbColor representing the socket colors
     */
    public List<OrbColor> getSocketColors() { return socketColors; }

    /**
     * Checks if this item is an orb item.
     * An orb item has a color and a granted upgrade ID, which is applied when the orb is inserted into a socket.
     * @return true if this item is an orb item, false otherwise
     */
    public boolean isOrbItem() { return orbColor != null && grantedUpgradeId != null; }

    /**
     * Gets the color of the orb if this item is an orb item.
     * If this item is not an orb item, this will return null.
     * @return the OrbColor of the orb, or null if this item is not an orb item
     */
    public @Nullable OrbColor getOrbColor() { return orbColor; }

    /**
     * Gets the ID of the upgrade granted when this orb is inserted into a socket.
     * If this item is not an orb item, this will return null.
     * @return the ID of the granted upgrade, or null if this item is not an orb item
     */
    public @Nullable String getGrantedUpgradeId() { return grantedUpgradeId; }

    /**
     * Gets the base attribute definitions for this item.
     * Base attributes are always applied to the item, independent of upgrades or orbs.
     * The map structure is: attributeKey -> level -> (range -> weight)
     * @return an unmodifiable map of base attribute definitions
     */
    public Map<String, Map<Integer, Map<double[], Integer>>> getBaseAttributeDefinitions() {
        return Collections.unmodifiableMap(baseAttributeDefinitions);
    }

    /**
     * Checks if this item has any base attribute definitions.
     * @return true if the item has base attributes defined
     */
    public boolean hasBaseAttributes() {
        return !baseAttributeDefinitions.isEmpty();
    }

    /** The value of a base attribute that every item of this level has, or null if it is rolled or not defined. */
    public @Nullable Double fixedBaseAttribute(String attribute, int level) {
        Map<Integer, Map<double[], Integer>> perLevel = baseAttributeDefinitions.get(attribute);
        if (perLevel == null) {
            return null;
        }
        Integer defined = perLevel.keySet().stream().filter(from -> from <= level).max(Integer::compare).orElse(null);
        Map<double[], Integer> ranges = defined == null ? Map.of() : perLevel.get(defined);
        if (ranges.size() != 1) {
            return null;
        }
        double[] range = ranges.keySet().iterator().next();
        return range[0] == range[1] ? range[0] : null;
    }

    /** What using this item does for a while, or null. */
    public @Nullable ItemBonus getBonus() {
        return bonus;
    }

    /** Supplies for the war chest of an alliance, or 0. */
    public int getWarSupplies() {
        return warSupplies;
    }

    /**
     * Rolls base attributes for the given item level.
     * @param level the item level to roll attributes for
     * @return a map of attribute keys to rolled values
     */
    public Map<String, Double> rollBaseAttributes(int level) {
        Map<String, Double> rolled = new HashMap<>();
        for (Map.Entry<String, Map<Integer, Map<double[], Integer>>> entry : baseAttributeDefinitions.entrySet()) {
            String attrKey = entry.getKey();
            Map<Integer, Map<double[], Integer>> perLevel = entry.getValue();

            // Find exact level or nearest lower level
            Map<double[], Integer> levelModifiers = perLevel.get(level);
            if (levelModifiers == null) {
                int best = Integer.MIN_VALUE;
                for (Integer defined : perLevel.keySet()) {
                    if (defined <= level && defined > best) best = defined;
                }
                if (best != Integer.MIN_VALUE) {
                    levelModifiers = perLevel.get(best);
                }
            }

            if (levelModifiers == null || levelModifiers.isEmpty()) continue;

            double value = HRandom.selectWeightedCurveValue(levelModifiers);
            rolled.put(attrKey, value);
        }
        return rolled;
    }

    /**
     * Gets the sound played when this item is placed, if it is placeable (has a block state)
     * If no custom sound is defined, it defaults to BLOCK_STONE_PLACE.
     * @return the placement sound
     */
    public @NotNull Sound getPlacementSound() {
        if (placementSound == null) {
            return Sound.BLOCK_STONE_PLACE;
        }
        return CraftSound.minecraftToBukkit(placementSound);
    }

    public DataComponentPatch getPatch() {
        return patch == null ? DataComponentPatch.EMPTY : patch;
    }

    /**
     * Gets the allowed upgrades for this item.
     * This is a set of upgrade IDs that can be applied to this item.
     * @return a set of allowed upgrade IDs
     */
    public Set<String> getAllowedUpgrades() {
        return allowedUpgrades;
    }

    public Set<String> getTags() {
        return tags;
    }

    public Identifier getItemModel() {
        return itemModel;
    }

    public Identifier getBaseItemKey() {
        return BuiltInRegistries.ITEM.getKey(baseItem);
    }

    public Identifier getEffectiveItemModel() {
        if (itemModel != null) {
            return itemModel;
        }
        Identifier patchItemModel = getPatchItemModel();
        return patchItemModel != null ? patchItemModel : getBaseItemKey();
    }

    private Identifier getPatchItemModel() {
        if (patch == null || patch == DataComponentPatch.EMPTY) {
            return null;
        }
        Object value = patch.map.get(DataComponents.ITEM_MODEL);
        if (value instanceof Identifier identifier) {
            return identifier;
        }
        return null;
    }

    public HItemLibrary getLibrary() {
        return library;
    }

    public ItemInteractionSettings getInteractionSettings() {
        return interactionSettings;
    }

    public Hephaestus getPlugin() {
        return plugin;
    }

    /**
     * Checks if this item is a vanilla item.
     * A vanilla item has the namespace "minecraft".
     * @return true if this item is a vanilla item, false otherwise
     */
    public boolean isVanilla() {
        return key.getNamespace().equals("minecraft");
    }

    /**
     * Whether the item is a vanilla material or our version of it, like our iron ingot that is based on the vanilla one.
     * Everything else only borrows its base item and is no material for vanilla recipes. The server has the same rule.
     */
    public boolean isVanillaMaterial() {
        return isVanilla() || key.getPath().equals(getBaseItemKey().getPath()) && baseItem.getDefaultInstance().getMaxStackSize() > 1;
    }

    private void load() {
        key = Identifier.parse(config.getString("key", "hephaestus:default"));
        if (BuiltInRegistries.ITEM.get(Identifier.parse(config.getString("baseItem", "minecraft:stone"))).isPresent()) {
            baseItem = BuiltInRegistries.ITEM.get(Identifier.parse(config.getString("baseItem", "minecraft:stone"))).get().value();
        } else {
            throw new RuntimeException("Base item not found: " + config.getString("baseItem"));
        }
        if (config.contains("model") && config.getString("model", null) != null) {
            itemModel = Identifier.parse(config.getString("model"));
        }
        if (config.contains("name")) {
            ConfigurationSection nameSection = config.getConfigurationSection("name");
            if (nameSection != null) {
                for (String key : nameSection.getKeys(false)) {
                    Locale locale;
                    if (key.contains("de")) {
                        locale = Locale.GERMANY;
                    } else {
                        locale = Locale.US;
                    }
                    String id =  this.key.toString().replace(":", ".");
                    plugin.registerTranslation("hephaestus.item." + id + ".name", locale, config.getString("name." + key));
                }
            }
        }
        if (config.contains("category")) {
            ConfigurationSection categorySection = config.getConfigurationSection("category");
            if (categorySection != null) {
                for (String key : categorySection.getKeys(false)) {
                    Locale locale;
                    if (key.contains("de")) {
                        locale = Locale.GERMANY;
                    } else {
                        locale = Locale.US;
                    }
                    String id = this.key.toString().replace(":", ".");
                    plugin.registerTranslation("hephaestus.item." + id + ".category", locale, config.getString("category." + key));
                }
            }
        }
        if (config.contains("flavour")) {
            ConfigurationSection descriptionSection = config.getConfigurationSection("flavour");
            if (descriptionSection != null) {
                for (String key : descriptionSection.getKeys(false)) {
                    Locale locale;
                    if (key.contains("de")) {
                        locale = Locale.GERMANY;
                    } else {
                        locale = Locale.US;
                    }
                    String id =  this.key.toString().replace(":", ".");
                    plugin.registerTranslation("hephaestus.item." + id + ".flavour", locale, config.getString("flavour." + key));
                }
            }
        }

        int currentVersion = SharedConstants.getCurrentVersion().dataVersion().version();
        if (config.contains("patch")) {
            try {
                JsonObject encoded = JsonParser.parseString(config.getString("patch")).getAsJsonObject();
                int version = componentVersion(encoded);
                patch = deserialize(encoded, version, currentVersion);
                patch = sanitizePatch(patch);
                needsSave = version < currentVersion;
            } catch (Exception e) {
                plugin.getLogger().warning("Error loading patch for item " + key + ": " + e.getMessage() + ", Data: " + config.getString("patch"));
                // Tags, sockets, orbs and attributes still apply without the patch. The file is left alone.
                patch = DataComponentPatch.EMPTY;
                patchUnreadable = true;
            }
        } else {
            needsSave = true;
        }
        // The vanilla snapshot is generated from the registry and can be rebuilt if unreadable.
        try {
            String vanilla = config.getString("vanilla");
            needsSave |= vanilla == null || componentVersion(JsonParser.parseString(vanilla).getAsJsonObject()) < currentVersion;
        } catch (RuntimeException invalidSnapshot) {
            needsSave = true;
        }

        if (config.contains("placedBlockData")) {
            blockData = Bukkit.getServer().createBlockData(config.getString("placedBlockData"));
            plugin.getBlockLibrary().register(this, blockData);
        }
        if (config.contains("breakSpeedModifier")) {
            breakSpeedModifier = (float) config.getDouble("breakSpeedModifier", 1.0f);
        }
        if (config.contains("placementSound")) {
            placementSound = BuiltInRegistries.SOUND_EVENT.get(Identifier.parse(config.getString("placementSound", "minecraft:block.stone.place"))).get().value();
        }
        if (config.contains("blockDrops")) {
            ConfigurationSection dropsSection = config.getConfigurationSection("blockDrops");
            if (dropsSection != null) {
                for (String dropKey : dropsSection.getKeys(false)) {
                    ConfigurationSection dropSection = dropsSection.getConfigurationSection(dropKey);
                    if (dropSection != null) {
                        // New format with full BlockDropEntry configuration
                        String itemId = dropSection.getString("itemId", dropKey);
                        double chance = dropSection.getDouble("chance", 1.0);
                        int minAmount = dropSection.getInt("minAmount", 1);
                        int maxAmount = dropSection.getInt("maxAmount", 1);
                        Set<String> requiredToolTags = new HashSet<>();
                        if (dropSection.contains("requiredToolTags")) {
                            requiredToolTags.addAll(dropSection.getStringList("requiredToolTags"));
                        }
                        blockDropEntries.add(new BlockDropEntry(itemId, chance, minAmount, maxAmount, requiredToolTags));
                    } else {
                        // Simp format - just item ID and chance
                        double chance = dropsSection.getDouble(dropKey, 1.0);
                        blockDropEntries.add(new BlockDropEntry(dropKey, chance, 1, 1, Set.of()));
                    }
                }
            }
        }
        if (config.contains("allowedUpgrades")) {
            List<String> allowedUpgrades = config.getStringList("allowedUpgrades");
            this.allowedUpgrades.addAll(allowedUpgrades);
        }
        if (config.contains("tags")) {
            List<String> tags = config.getStringList("tags");
            this.tags.addAll(tags);
        }
        // Orb sockets on equipment
        if (config.contains("sockets")) {
            for (String s : config.getStringList("sockets")) {
                OrbColor c = OrbColor.fromString(s);
                if (c != null) socketColors.add(c);
            }
        }
        // Orb item definition
        if (config.contains("orbColor")) {
            orbColor = OrbColor.fromString(config.getString("orbColor"));
        }
        if (config.contains("grantedUpgrade")) {
            grantedUpgradeId = config.getString("grantedUpgrade");
        }
        if (isOrbItem()) {
            tags.add("orb");
        }

        // Load base attributes with level-based random ranges
        if (config.contains("baseAttributes")) {
            ConfigurationSection baseAttrSection = config.getConfigurationSection("baseAttributes");
            if (baseAttrSection != null) {
                for (String attrKey : baseAttrSection.getKeys(false)) {
                    String fullKey = attrKey.contains(":") ? attrKey : "minecraft:" + attrKey;
                    Map<Integer, Map<double[], Integer>> levelModifiers = new HashMap<>();

                    // Check if it's a simple value or level-based config
                    if (baseAttrSection.isDouble(attrKey) || baseAttrSection.isInt(attrKey)) {
                        // Simple fixed value - apply at all levels
                        double value = baseAttrSection.getDouble(attrKey);
                        Map<double[], Integer> fixedRange = new HashMap<>();
                        fixedRange.put(new double[]{value, value}, 1);
                        levelModifiers.put(0, fixedRange);
                    } else {
                        // Level-based config like upgrades
                        ConfigurationSection perAttribute = baseAttrSection.getConfigurationSection(attrKey);
                        if (perAttribute != null) {
                            for (String levelKey : perAttribute.getKeys(false)) {
                                int level;
                                try { level = Integer.parseInt(levelKey); } catch (NumberFormatException ex) { continue; }

                                // A single number is the same for every item of this level
                                if (perAttribute.get(levelKey) instanceof Number fixed) {
                                    levelModifiers.put(level, Map.of(new double[]{fixed.doubleValue(), fixed.doubleValue()}, 1));
                                    continue;
                                }

                                // Check if it's a list-based config (with min/max/weight entries)
                                List<Map<?, ?>> rangeList = perAttribute.getMapList(levelKey);
                                if (!rangeList.isEmpty()) {
                                    Map<double[], Integer> rangeWeights = new HashMap<>();
                                    for (Map<?, ?> rangeMap : rangeList) {
                                        Object minObj = rangeMap.get("min");
                                        Object maxObj = rangeMap.get("max");
                                        Object weightObj = rangeMap.get("weight");

                                        if (minObj instanceof Number && maxObj instanceof Number && weightObj instanceof Number) {
                                            double min = ((Number) minObj).doubleValue();
                                            double max = ((Number) maxObj).doubleValue();
                                            int weight = ((Number) weightObj).intValue();

                                            if (weight > 0 && max >= min) {
                                                rangeWeights.put(new double[]{min, max}, weight);
                                            }
                                        }
                                    }
                                    if (!rangeWeights.isEmpty()) {
                                        levelModifiers.put(level, rangeWeights);
                                    }
                                    continue;
                                }

                                // Fall back to discrete value format
                                ConfigurationSection valueSection = perAttribute.getConfigurationSection(levelKey);
                                if (valueSection == null) continue;

                                Map<double[], Integer> weights = new HashMap<>();
                                for (String valueKey : valueSection.getKeys(false)) {
                                    try {
                                        double val = Double.parseDouble(valueKey);
                                        int weight = valueSection.getInt(valueKey, 0);
                                        if (weight > 0) {
                                            weights.put(new double[]{val, val}, weight);
                                        }
                                    } catch (NumberFormatException ignored) {}
                                }
                                if (!weights.isEmpty()) {
                                    levelModifiers.put(level, weights);
                                }
                            }
                        }
                    }

                    if (!levelModifiers.isEmpty()) {
                        baseAttributeDefinitions.put(fullKey, levelModifiers);
                        plugin.getLogger().fine("Loaded base attribute " + fullKey + " with " + levelModifiers.size() + " level definitions for item " + key);
                    }
                }
            }
        }

        bonus = ItemBonus.load(config);
        if (bonus == null) {
            ItemBonus.validate(config).forEach(problem -> plugin.getLogger().warning(key + ": " + problem));
        }
        warSupplies = Math.max(0, config.getInt("warSupplies"));
        levelWeights = HRandom.loadWeights(config, "random.level");
        if (!levelWeights.isEmpty()) {
            plugin.getLogger().fine("Loaded " + levelWeights.size() + " level weights for item " + key);
        }
        // Load level-specific rarity and slot weights
        if (config.contains("random.rarity")) {
            var levelSpecificRaritySection = config.getConfigurationSection("random.rarity");
            for (String levelKey : levelSpecificRaritySection.getKeys(false)) {
                int level = Integer.parseInt(levelKey);
                rarityWeights.put(level, HRandom.loadWeights(config, "random.rarity." + levelKey));
            }
        }
        if (config.contains("random.slots")) {
            var levelSpecificSlotsSection = config.getConfigurationSection("random.slots");
            for (String levelKey : levelSpecificSlotsSection.getKeys(false)) {
                int level = Integer.parseInt(levelKey);
                slotWeights.put(level, HRandom.loadWeights(config, "random.slots." + levelKey));
            }
        }
        if (config.contains("random.socketPatterns")) {
            ConfigurationSection spRoot = config.getConfigurationSection("random.socketPatterns");
            for (String rarityKey : spRoot.getKeys(false)) {
                HRarity r;
                try { r = HRarity.valueOf(rarityKey.toUpperCase(Locale.ROOT)); } catch (Exception ex) { continue; }
                Map<Integer, Map<String,Integer>> perLevel = new HashMap<>();
                ConfigurationSection raritySection = spRoot.getConfigurationSection(rarityKey);
                for (String levelKey : raritySection.getKeys(false)) {
                    int lvl;
                    try { lvl = Integer.parseInt(levelKey); } catch (NumberFormatException ex) { continue; }
                    Map<String,Integer> weights = HRandom.loadWeights(config, "random.socketPatterns."+rarityKey+"."+levelKey);
                    // loadWeights returns Map<String,Integer> but uses generic; ensure only string keys kept
                    perLevel.put(lvl, new HashMap<>(weights));
                }
                socketPatternWeights.put(r, perLevel);
            }
        }
        if (config.contains("rightClickSpells")) {
            namesSpells = true;
            List<String> spells = config.getStringList("rightClickSpells");
            for (String spell : spells) {
                SpellData spellData = Bukkit.getServer().getSpellbookAPI().getLibrary().getSpellByID(spell);
                if (spellData != null) {
                    rightClickSpells.add(spellData);
                } else {
                    plugin.getLogger().warning("Spell not found: " + spell + " for item " + key);
                }
            }
            plugin.getLogger().fine("Loaded " + rightClickSpells.size() + " right-click spells for item " + key);
        }
        if (config.contains("interactions")) {
            interactionSettings = ItemInteractionSettings.deserialize(config.getConfigurationSection("interactions"));
        }
        if (patch == null) {
            patch = DataComponentPatch.EMPTY;
        }
        if (!needsSave) {
            // Only saving needs it, and that is rare enough to read the file again
            config = null;
        }
    }

    /** Whether loading the same file again would give the same item. */
    boolean canBeReused() {
        // Unknown spells may have been added since, and unsaved changes are dropped by a reload
        return !needsSave && !patchUnreadable && !namesSpells;
    }

    boolean needsSave() {
        return needsSave && !patchUnreadable;
    }

    public void save(File file) {
        YamlConfiguration config = this.config;
        if (config == null) {
            config = new YamlConfiguration();
            if (this.file != null) {
                try {
                    config.load(this.file);
                } catch (IOException | InvalidConfigurationException e) {
                    // Everything we do not write below would be lost
                    plugin.getLogger().warning("Could not save item " + key + ", as " + this.file + " can no longer be read: " + e.getMessage());
                    return;
                }
            }
        }
        config.set("key", key.toString());
        config.setComments("key", List.of("The key of the item. This is used to identify the item in the game, e.g. in /give",
                "This should be unique and follow the format namespace:path.",
                "Our regular custom items use the namespace 'erethon'."));
        config.set("baseItem", BuiltInRegistries.ITEM.getKey(baseItem).toString());
        config.setComments("baseItem", List.of("The base item this custom item is based on. If this is a vanilla item, this will be the vanilla item."));
        try {
            if (patch == null) {
                patch = DataComponentPatch.EMPTY;
            }
            DataComponentMap defaultComponents = baseItem.components();
            DataComponentPatch.Builder defaultBuilder = DataComponentPatch.builder();
            // Sort components by their registry key to ensure consistent ordering, so we don't cause git diff noise
            defaultComponents.stream()
                    .sorted((a, b) -> {
                        String keyA = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(a.type()).toString();
                        String keyB = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(b.type()).toString();
                        return keyA.compareTo(keyB);
                    })
                    .forEach(component -> {
                        addComponentToBuilder(defaultBuilder, component, defaultComponents);
                    });
            DataComponentPatch patchToSave = patch;
            if (!key.getNamespace().equals("minecraft")) {
                CompoundTag tag = new CompoundTag();
                tag.putString("hephaestus-id", key.toString());
                DataComponentPatch.Builder tmp = DataComponentPatch.builder();
                tmp.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                tmp.copy(patch); // original patch contents
                patchToSave = tmp.build();
            }
            DataComponentPatch defaultPatch = defaultBuilder.build();
            config.set("vanilla", serialize(defaultPatch));
            config.set("patch", serialize(patchToSave));
            config.setComments("patch", List.of("Our patch, as JSON. This is used to actually modify the item",
                    "See https://minecraft.wiki/w/Data_component_format for all possible components.",
                    "Components here will override vanilla components."));
        } catch (Exception e) {
            plugin.getLogger().warning("Error saving patch for item " + key + ": " + e.getMessage() + ", Data: " + patch + ", Default: " + baseItem.components());
            return;
        }
        if (blockData != null) {
            config.set("placedBlockData", blockData.getAsString());
        }
        try {
            Path target = file.toPath().toAbsolutePath();
            Files.createDirectories(target.getParent());
            Path temporary = Files.createTempFile(target.getParent(), ".hephaestus-", ".tmp");
            try {
                config.save(temporary.toFile());
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
            needsSave = false;
            this.config = null;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save item " + key + " to " + file + ": " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void addComponentToBuilder(DataComponentPatch.Builder builder, TypedDataComponent<?> component, DataComponentMap components) {
        DataComponentType<T> type = (DataComponentType<T>) component.type();
        T value = (T) components.get(type);
        builder.set(type, value);
    }

    public static String serialize(DataComponentPatch patch) {
        RegistryOps<JsonElement> ops = CraftRegistry.getMinecraftRegistry().createSerializationContext(JsonOps.INSTANCE);
        net.minecraft.world.item.component.CustomData.SERIALIZE_CUSTOM_AS_SNBT.set(true); // This is needed for custom components. Vanilla deserialize will handle it fine
        DataResult<JsonElement> result;
        try {
            result = DataComponentPatch.CODEC.encodeStart(ops, patch);
        } finally {
            net.minecraft.world.item.component.CustomData.SERIALIZE_CUSTOM_AS_SNBT.set(false);
        }
        if (result.error().isPresent()) {
            throw new RuntimeException("Error serializing DataComponentPatch: " + result.error().get().message());
        }
        JsonObject tag = result.result().get().getAsJsonObject();
        // Add the current data version, so DFU can update the component if needed
        tag.addProperty("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        return gson.toJson(tag);
    }

    public static DataComponentPatch deserialize(String string) {
        JsonObject element = JsonParser.parseString(string).getAsJsonObject();
        return deserialize(element, componentVersion(element), SharedConstants.getCurrentVersion().dataVersion().version());
    }

    private static int componentVersion(JsonObject element) {
        return element.has("DataVersion") ? element.get("DataVersion").getAsInt() : -1;
    }

    private static DataComponentPatch deserialize(JsonObject element, int dataVersion, int currentVersion) {
        if (dataVersion > currentVersion) {
            throw new IllegalArgumentException("Component patch requires newer Minecraft data version " + dataVersion);
        }
        // Not a component. The data fixer would rename it to minecraft:DataVersion, which then fails to decode.
        element.remove("DataVersion");
        if (dataVersion >= 0 && dataVersion < currentVersion) {
            element = (JsonObject) MinecraftServer.getServer().getFixerUpper().update(References.DATA_COMPONENTS, new Dynamic(JsonOps.INSTANCE, element), dataVersion, currentVersion).getValue();
        }
        RegistryOps<JsonElement> ops = CraftRegistry.getMinecraftRegistry().createSerializationContext(JsonOps.INSTANCE);
        return DataComponentPatch.CODEC.decode(ops, element).getOrThrow().getFirst();
    }

    private DataComponentPatch sanitizePatch(DataComponentPatch original) {
        if (original == null || original == DataComponentPatch.EMPTY) {
            return original;
        }
        // The wear belongs to the stack as well, or every update would repair it
        if (!original.map.containsKey(DataComponents.CUSTOM_DATA) && !original.map.containsKey(DataComponents.DAMAGE)) {
            return original;
        }
        DataComponentPatch sanitized = original.forget(type -> type == DataComponents.CUSTOM_DATA || type == DataComponents.DAMAGE);
        plugin.getLogger().fine("Stripped CUSTOM_DATA and DAMAGE from patch for " + key);
        return sanitized;
    }

    /**
     * Like the pattern a drop gets, but if none is configured for the rarity and level, the closest one counts.
     *
     * @return null if no pattern is configured at all
     */
    @Nullable String closestSocketPattern(HRarity rarity, int level) {
        return socketPatternWeights.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<HRarity, ?> entry) -> entry.getKey().compareTo(rarity) > 0)
                        .thenComparing(entry -> Math.abs(entry.getKey().ordinal() - rarity.ordinal())))
                .map(entry -> {
                    TreeMap<Integer, Map<String, Integer>> byLevel = new TreeMap<>(entry.getValue());
                    byLevel.values().removeIf(Map::isEmpty);
                    if (byLevel.isEmpty()) return null;
                    Map.Entry<Integer, Map<String, Integer>> closest = byLevel.floorEntry(level);
                    return HRandom.selectWeightedRandomValue((closest == null ? byLevel.firstEntry() : closest).getValue());
                })
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    boolean hasLevels() {
        return !levelWeights.isEmpty();
    }

    private void applyRandomSocketPattern(HItemStack stack, int level) {
        if (socketPatternWeights.isEmpty()) return;
        HRarity rarity = stack.getRarity();
        Map<Integer, Map<String, Integer>> byLevel = socketPatternWeights.get(rarity);
        if (byLevel == null || byLevel.isEmpty()) return;
        // find direct or nearest lower level definition
        Map<String,Integer> patternMap = byLevel.get(level);
        if (patternMap == null) {
            int best = Integer.MIN_VALUE;
            for (Integer defined : byLevel.keySet()) {
                if (defined <= level && defined > best) best = defined;
            }
            if (best != Integer.MIN_VALUE) patternMap = byLevel.get(best);
        }
        if (patternMap == null || patternMap.isEmpty()) return;
        String pattern = HRandom.selectWeightedRandomValue(patternMap);
        if (pattern == null || pattern.isBlank()) return;
        stack.applySocketPattern(pattern);
        stack.setMaxUpgrades(stack.getSockets().size());
    }

}
