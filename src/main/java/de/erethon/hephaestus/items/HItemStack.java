package de.erethon.hephaestus.items;

import de.erethon.hephaestus.refining.RefiningConfig;
import de.erethon.hephaestus.supplies.ItemBonus;
import java.util.TreeMap;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.orbs.OrbColor;
import de.erethon.hephaestus.items.orbs.OrbSocket;
import de.erethon.hephaestus.items.upgrades.HAttributeModifyingUpgrade;
import de.erethon.hephaestus.items.upgrades.HItemUpgrade;
import de.erethon.hephaestus.items.upgrades.HRolledUpgrade;
import de.erethon.hephaestus.utils.HUpgradeResult;
import io.papermc.paper.adventure.PaperAdventure;
import io.papermc.paper.datacomponent.DataComponentTypes;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.translation.TranslationStore;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.text.MessageFormat;
import java.util.Optional;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// A HItemStack is an item in the world, and has various properties. It references a HItem, which is the base item and acts as a template for the item.
public class HItemStack {

    private static final MiniMessage miniMessage = MiniMessage.miniMessage();

    /** Multiplies the power of whoever holds the weapon. 100 changes nothing. */
    public static final String WEAPON_STRENGTH = "hephaestus:weapon_strength";
    /** What makes a kind of weapon. A smith cannot improve it, and it only counts for the weapon in the main hand. */
    private static final Set<String> HANDLING = Set.of("minecraft:attack_speed", "minecraft:entity_interaction_range");
    private static final List<Identifier> POWER = List.of(Identifier.withDefaultNamespace("advantage_physical"),
            Identifier.withDefaultNamespace("advantage_magical"));

    private static final String VERSION = "version";
    /** Raise this when stacks are built differently, so the ones that exist are built again. */
    private static final int FORMAT = 1;
    /** What only the item file decides about. The rest of a stack can come from players. */
    private static final List<DataComponentType<?>> DEFINED = List.of(DataComponents.MAX_DAMAGE, DataComponents.MAX_STACK_SIZE,
            DataComponents.UNBREAKABLE, DataComponents.FOOD, DataComponents.CONSUMABLE, DataComponents.USE_REMAINDER,
            DataComponents.USE_COOLDOWN, DataComponents.EQUIPPABLE, DataComponents.TOOL, DataComponents.WEAPON, DataComponents.GLIDER,
            DataComponents.DAMAGE_RESISTANT, DataComponents.ENCHANTMENT_GLINT_OVERRIDE, DataComponents.ITEM_MODEL, DataComponents.CUSTOM_MODEL_DATA);

    private HItem item;
    private int itemLevel = 0;
    private HRarity rarity = HRarity.COMMON;
    private int maxUpgrades = 0;
    private int reinforcement = 0;
    private String playerAddedFlavourText = "";
    private String playerAddedName = "";
    private final List<HRolledUpgrade> upgrades = new ArrayList<>();
    private final List<OrbSocket> sockets = new ArrayList<>();
    private final Map<String, Double> rolledBaseAttributes = new HashMap<>();
    /** Orbs whose upgrade is missing at the moment. They do nothing, but are not lost. */
    private final CompoundTag unknownUpgrades = new CompoundTag();
    /** Whether the stack was built completely from the current item file. */
    private boolean current;

    private ItemStack stack;

    public HItemStack(HItem item) {
        this.item = item;
        stack = new ItemStack(item.getBaseItem());
        current = true;
        initSockets();
        update();
    }

    public HItemStack(HItem item, ItemStack stack) {
        this.stack = stack;
        this.item = item;
        initSockets();
        loadDataFromNBT();
        if (item == null) {
            return;
        }
        reconcileSocketUpgrades();
        update();
    }

    public HItemStack(HItem item, org.bukkit.inventory.ItemStack stack) {
        this.item = item;
        this.stack = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack);
        initSockets();
        loadDataFromNBT();
        reconcileSocketUpgrades();
        update();
    }

    private HItemStack(ItemStack stack, HItem item) {
        this.item = item;
        this.stack = stack;
        initSockets();
        loadDataFromNBT();
        reconcileSocketUpgrades();
    }

    /** Reads the data of a stack from a copy, without rolling, updating or changing anything. */
    public static HItemStack read(HItem item, ItemStack stack) {
        ItemStack copy = stack.copy();
        CustomData custom = copy.get(DataComponents.CUSTOM_DATA);
        if (custom != null) {
            // Copies of a stack share their custom data
            copy.set(DataComponents.CUSTOM_DATA, CustomData.of(custom.copyTag()));
        }
        return new HItemStack(copy, item);
    }

    /** Like {@code new HItemStack(item, stack).getRequiredLevel()}, without changing the stack. */
    public static int requiredLevel(HItem item, ItemStack stack) {
        // Items without data have no level and no orbs
        return stack.has(DataComponents.CUSTOM_DATA) ? read(item, stack).getRequiredLevel() : 0;
    }

    /** Whether the item file changed since the stack was built. Cheap, and changes nothing. */
    public static boolean isOutdated(HItem item, ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (item == null || custom == null) {
            return false;
        }
        CompoundTag data = custom.getUnsafe().getCompoundOrEmpty("hephaestus-data");
        if (item.isVanilla() && data.isEmpty()) {
            return false;
        }
        return data.getIntOr(VERSION, 0) != version(item, data.getIntOr("reinforcement", 0));
    }

    /**
     * Builds a stack again from the current item file. It keeps everything that was rolled or earned: level, rarity,
     * rolled values, orbs, reinforcement, names, wear and data of other plugins.
     *
     * @return a new stack, the old one stays as it is
     */
    public static ItemStack refreshed(HItem item, ItemStack old) {
        HItemStack fresh = read(item, old);
        fresh.current = true;
        if (item.hasBaseAttributes()) {
            item.rollBaseAttributes(fresh.itemLevel).forEach(fresh.rolledBaseAttributes::putIfAbsent);
        }
        if (fresh.stack.getItem() != item.getBaseItem()) {
            fresh.stack.setItem(item.getBaseItem());
        }
        for (DataComponentType<?> type : DEFINED) {
            fresh.reset(type);
        }
        fresh.update();
        if (old.getDamageValue() > 0) {
            if (fresh.stack.isDamageableItem()) {
                fresh.stack.setDamageValue(Wear.scale(old.getDamageValue(), old.getMaxDamage(), fresh.stack.getMaxDamage()));
            } else {
                fresh.reset(DataComponents.DAMAGE);
            }
        }
        return fresh.stack;
    }

    private <T> void reset(DataComponentType<T> type) {
        stack.set(type, stack.getPrototype().get(type));
    }

    private static int version(HItem item, int reinforcement) {
        RefiningConfig refining = Hephaestus.INSTANCE.getRefining().config();
        int granted = item.getGrantedUpgradeId() == null ? 0 : item.getLibrary().getUpgradeVersion(item.getGrantedUpgradeId());
        return Objects.hash(FORMAT, item.getVersion(), granted, refining.factor(reinforcement), refining.orbLimit(0, reinforcement));
    }

    public ItemStack getVanillaStack() {
        return stack;
    }

    public org.bukkit.inventory.ItemStack getBukkitStack() {
        stack.applyComponents(item.getPatch());
        rebuildAttributes(); // Rebuild attributes after applying patch to ensure upgrade attributes are applied
        saveChanges();
        if (!item.isVanilla()) {
            updateVisuals();
        }
        return org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitMirror(stack);
    }

    public HItem getItem() {
        return item;
    }

    public void setItemLevel(int itemLevel) {
        this.itemLevel = itemLevel;
        // Roll base attributes for this level if not already set
        if (item != null && item.hasBaseAttributes() && rolledBaseAttributes.isEmpty()) {
            rollBaseAttributes();
        }
        saveChanges();
        rebuildAttributes();
        updateVisuals();
    }

    /**
     * Rolls the base attributes for this item based on the current item level.
     * This will replace any previously rolled base attributes.
     */
    public void rollBaseAttributes() {
        if (item == null || !item.hasBaseAttributes()) return;
        rolledBaseAttributes.clear();
        rolledBaseAttributes.putAll(item.rollBaseAttributes(itemLevel));
    }

    /**
     * Gets the rolled base attributes for this item stack.
     * @return an unmodifiable map of attribute keys to rolled values
     */
    public Map<String, Double> getRolledBaseAttributes() {
        return Collections.unmodifiableMap(rolledBaseAttributes);
    }

    /** The base attributes with everything that smiths added. */
    public Map<String, Double> getBaseAttributes() {
        double factor = Hephaestus.INSTANCE.getRefining().config().factor(reinforcement);
        Map<String, Double> values = new TreeMap<>();
        rolledBaseAttributes.forEach((key, value) -> values.put(key, HANDLING.contains(key) ? value : value * factor));
        return values;
    }

    /** Values that all items of a kind share follow the item file, also on items that already exist. */
    private void updateFixedAttributes() {
        if (item == null || !item.hasBaseAttributes()) {
            return;
        }
        rolledBaseAttributes.keySet().retainAll(item.getBaseAttributeDefinitions().keySet());
        for (String key : item.getBaseAttributeDefinitions().keySet()) {
            Double value = item.fixedBaseAttribute(key, itemLevel);
            if (value != null) {
                rolledBaseAttributes.put(key, value);
            }
        }
    }

    /** How often a smith has improved the item. */
    public int getReinforcement() {
        return reinforcement;
    }

    public void setReinforcement(int reinforcement) {
        this.reinforcement = Math.clamp(reinforcement, 0, RefiningConfig.MOST_STEPS);
        // Copies of a stack share their custom data, and saving writes into it
        if (stack.has(DataComponents.CUSTOM_DATA)) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(stack.get(DataComponents.CUSTOM_DATA).copyTag()));
        }
        saveChanges();
        rebuildAttributes();
        updateVisuals();
    }

    public int getItemLevel() {
        return itemLevel;
    }

    /** The highest level of orbs that fit into the item. */
    public int getOrbLimit() {
        return Hephaestus.INSTANCE.getRefining().config().orbLimit(itemLevel, reinforcement);
    }

    /** The level a character needs to use the item: its own, or that of its strongest orb. */
    public int getRequiredLevel() {
        return upgrades.stream().mapToInt(HRolledUpgrade::getSourceItemLevel).reduce(itemLevel, Math::max);
    }

    public void setRarity(HRarity rarity) {
        this.rarity = rarity;
        saveChanges();
        updateVisuals();
    }

    public HRarity getRarity() {
        return rarity;
    }

    public void setMaxUpgrades(int maxUpgrades) {
        this.maxUpgrades = maxUpgrades;
        saveChanges();
        updateVisuals();
    }

    public int getMaxUpgrades() {
        return maxUpgrades;
    }

    public HUpgradeResult rollAndAddUpgrade(String id) {
        if (upgrades.size() >= maxUpgrades) {
            return HUpgradeResult.TOO_MANY_UPGRADES;
        }
        HItemUpgrade upgrade = item.getPlugin().getLibrary().getUpgrade(id);
        if (upgrade == null) {
            return HUpgradeResult.INVALID_UPGRADE;
        }
        if (!item.getAllowedUpgrades().contains(id) && !item.getAllowedUpgrades().isEmpty()) {
            return HUpgradeResult.INVALID_ITEM;
        }
        if (upgrade.getValidItems().stream().noneMatch(i -> i.equals(item.getBukkitKey())) && !upgrade.getValidItems().isEmpty()) {
            return HUpgradeResult.INVALID_ITEM;
        }
        if (upgrade.getMinimumLevel() > itemLevel) {
            return HUpgradeResult.TOO_LOW_LEVEL;
        }
        boolean hasRequired = true;
        for (String required : upgrade.getRequiredUpgrades()) {
            if (upgrades.stream().noneMatch(u -> u.getUpgrade().getId().equals(required))) {
                hasRequired = false;
                break;
            }
        }
        if (!hasRequired && !upgrade.getRequiredUpgrades().isEmpty()) {
            return HUpgradeResult.MISSING_REQUIRED_UPGRADE;
        }
        boolean hasIncompatible = false;
        for (String incompatible : upgrade.getIncompatibleUpgrades()) {
            if (upgrades.stream().anyMatch(u -> u.getUpgrade().getId().equals(incompatible))) {
                hasIncompatible = true;
                break;
            }
        }
        if (hasIncompatible && !upgrade.getIncompatibleUpgrades().isEmpty()) {
            return HUpgradeResult.INCOMPATIBLE_UPGRADE;
        }
        HRolledUpgrade rolledUpgrade = upgrade.roll(this);
        if (rolledUpgrade == null) {
            return HUpgradeResult.INVALID_UPGRADE;
        }
        upgrades.add(rolledUpgrade);
        saveChanges();
        updateVisuals();
        item.getPlugin().getLogger().fine("Added upgrade " + rolledUpgrade.getId() + " to item " + item.getKey());
        return HUpgradeResult.SUCCESS;
    }

    public void removeUpgrade(HRolledUpgrade upgrade) {
        // Remove by matching socket index and upgrade ID, not by object identity
        int socketIndex = upgrade.getSocketIndex();
        String upgradeId = upgrade.getId();
        boolean removed = upgrades.removeIf(u -> u.getId().equals(upgradeId) && u.getSocketIndex() == socketIndex);
        // If this upgrade was in a socket, clear the socket
        if (socketIndex >= 0 && socketIndex < sockets.size()) {
            sockets.get(socketIndex).setInserted(null);
        }
        saveChanges();
        rebuildAttributes();
        updateVisuals();
    }

    public void removeUpgrade(HItemUpgrade upgrade) {
        upgrades.removeIf(u -> u.getUpgrade().equals(upgrade));
        saveChanges();
        rebuildAttributes();
        updateVisuals();
    }

    public List<HRolledUpgrade> getUpgrades() {
        return new ArrayList<>(upgrades);
    }

    private void initSockets() {
        sockets.clear();
        if (item == null) return;
        for (OrbColor c : item.getSocketColors()) {
            sockets.add(new OrbSocket(c));
        }
    }

    public void applySocketPattern(String pattern) {
        sockets.clear();
        if (pattern == null) return;
        pattern = pattern.trim();
        if (pattern.isEmpty()) return;
        // Pattern may be comma or space separated tokens or just letters. Accept formats like "RBG", "R,B,G", "RED BLUE PRISMATIC"
        String normalized = pattern.replace(",", " ").replace("-", " ");
        if (normalized.matches("^[A-Za-z]+$") && !normalized.contains(" ")) {
            for (char ch : normalized.toCharArray()) {
                OrbColor c = switch (Character.toUpperCase(ch)) {
                    case 'R' -> OrbColor.RED;
                    case 'B' -> OrbColor.BLUE;
                    case 'G' -> OrbColor.GREEN;
                    case 'P' -> OrbColor.PRISMATIC;
                    default -> null;
                };
                if (c != null) sockets.add(new OrbSocket(c));
            }
        } else {
            for (String token : normalized.split(" ")) {
                if (token.isBlank()) continue;
                OrbColor c = OrbColor.fromString(token);
                if (c != null) sockets.add(new OrbSocket(c));
            }
        }
        saveChanges();
    }

    private void reconcileSocketUpgrades() {
        for (HRolledUpgrade u : upgrades) {
            int idx = u.getSocketIndex();
            if (idx >= 0 && idx < sockets.size()) {
                sockets.get(idx).setInserted(u);
            }
        }
    }

    public List<OrbSocket> getSockets() {
        return new ArrayList<>(sockets);
    }

    public boolean hasSockets() {
        return !sockets.isEmpty();
    }

    public HUpgradeResult insertOrb(HItemStack orbStack) {
        if (orbStack == null || orbStack.getItem() == null || !orbStack.getItem().isOrbItem()) {
            return HUpgradeResult.INVALID_UPGRADE;
        }
        if (!hasSockets()) {
            return HUpgradeResult.INVALID_ITEM;
        }
        if (orbStack.getItemLevel() > getOrbLimit()) {
            return HUpgradeResult.TOO_LOW_LEVEL; // item too low level for orb
        }
        OrbColor orbColor = orbStack.getItem().getOrbColor();
        String upgradeId = orbStack.getItem().getGrantedUpgradeId();
        if (upgradeId == null) {
            return HUpgradeResult.INVALID_UPGRADE;
        }
        // Find matching socket
        int firstColorMismatchSocket = -1;
        for (int i = 0; i < sockets.size(); i++) {
            OrbSocket s = sockets.get(i);
            if (!s.isEmpty()) continue;
            boolean colorMatch = s.getColor() == OrbColor.PRISMATIC || orbColor == OrbColor.PRISMATIC || s.getColor() == orbColor;
            if (colorMatch) {
                // Pass orb level and rarity so we can recreate the orb later
                HUpgradeResult res = addUpgradeToSocket(upgradeId, i, orbStack.getItemLevel(), orbStack.getItem().getKey().toString(), orbStack.getRarity().name());
                return res;
            } else if (firstColorMismatchSocket == -1) {
                firstColorMismatchSocket = i;
            }
        }
        if (firstColorMismatchSocket != -1) {
            return HUpgradeResult.SOCKET_COLOR_MISMATCH;
        }
        return HUpgradeResult.NO_EMPTY_SOCKET;
    }

    /** Says why an orb did not fit, with the colors or levels that got in the way. */
    public Component describeOrbFailure(HUpgradeResult result, HItemStack orbStack) {
        if (result == HUpgradeResult.SOCKET_COLOR_MISMATCH) {
            List<Component> free = sockets.stream().filter(OrbSocket::isEmpty).map(OrbSocket::getColor).distinct()
                    .map(OrbColor::displayComponent).toList();
            return Component.translatable("hephaestus.upgrade.orb.color_mismatch",
                    orbStack.getItem().getOrbColor().displayComponent(),
                    Component.join(JoinConfiguration.commas(true), free));
        }
        if (result == HUpgradeResult.TOO_LOW_LEVEL && orbStack.getItemLevel() > getOrbLimit()) {
            return Component.translatable("hephaestus.upgrade.orb.level_too_high",
                    Component.text(orbStack.getItemLevel()), Component.text(getOrbLimit()));
        }
        return Component.translatable(result.translationKey());
    }

    private HUpgradeResult addUpgradeToSocket(String upgradeId, int socketIndex, int sourceLevel, String sourceItemId, String sourceItemRarity) {
        if (socketIndex < 0 || socketIndex >= sockets.size()) return HUpgradeResult.INVALID_ITEM;
        OrbSocket socket = sockets.get(socketIndex);
        if (!socket.isEmpty()) return HUpgradeResult.INVALID_ITEM;
        HItemUpgrade upgrade = item.getPlugin().getLibrary().getUpgrade(upgradeId);
        if (upgrade == null) return HUpgradeResult.INVALID_UPGRADE;
        if (upgrade.getMinimumLevel() > getOrbLimit()) {
            return HUpgradeResult.TOO_LOW_LEVEL;
        }
        for (String req : upgrade.getRequiredUpgrades()) {
            if (upgrades.stream().noneMatch(u -> u.getId().equals(req))) {
                return HUpgradeResult.MISSING_REQUIRED_UPGRADE;
            }
        }
        for (String inc : upgrade.getIncompatibleUpgrades()) {
            if (upgrades.stream().anyMatch(u -> u.getId().equals(inc))) {
                return HUpgradeResult.INCOMPATIBLE_UPGRADE;
            }
        }
        // Roll using the provided source level (orb's level)
        HRolledUpgrade rolled = upgrade.rollAtLevel(this, sourceLevel);
        if (rolled == null) return HUpgradeResult.INVALID_UPGRADE;
        if (rolled.getValues() == null || rolled.getValues().isEmpty()) return HUpgradeResult.NO_EFFECT;
        // Copies of a stack share their custom data, and saving writes into it
        if (stack.has(DataComponents.CUSTOM_DATA)) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(stack.get(DataComponents.CUSTOM_DATA).copyTag()));
        }
        rolled.setSocketIndex(socketIndex);
        rolled.setSourceItemId(sourceItemId);
        rolled.setSourceItemLevel(sourceLevel);
        rolled.setSourceItemRarity(sourceItemRarity);
        upgrades.add(rolled);
        socket.setInserted(rolled);
        saveChanges();
        rebuildAttributes();
        updateVisuals();
        return HUpgradeResult.SUCCESS;
    }

    public HItemStack update() {
        if (stack.getItem() != item.getBaseItem()) {
            stack.setItem(item.getBaseItem());
        }
        stack.applyComponents(item.getPatch());
        CompoundTag custom = stack.has(DataComponents.CUSTOM_DATA)
                ? stack.get(DataComponents.CUSTOM_DATA).getUnsafe()
                : new CompoundTag();

        // Only set hephaestus-id if it's missing or empty - preserve existing custom item IDs
        if (custom.getString("hephaestus-id").isEmpty() && item != null) {
            custom.putString("hephaestus-id", item.getKey().toString());
        }

        CustomData.set(DataComponents.CUSTOM_DATA, stack, custom);
        rebuildAttributes();
        saveChanges();
        if (!item.isVanilla()) {
            updateVisuals();
        }
        return this;
    }

    public void updateVisuals() {
        if (item.isVanilla()) {
            return;
        }
        String id = item.getKey().toString().replace(":", ".");
        net.minecraft.network.chat.Component nameComponent = net.minecraft.network.chat.Component.translatable("hephaestus.item." + id + ".name");
        if (!playerAddedName.isEmpty()) {
            Component advComponent = miniMessage.deserialize(playerAddedName);
            nameComponent = PaperAdventure.asVanilla(advComponent);
        }
        stack.set(DataComponents.ITEM_NAME, nameComponent);
        if (item.getItemModel() != null) {
            stack.set(DataComponents.ITEM_MODEL, item.getItemModel());
        }
        stack.set(DataComponents.LORE, new ItemLore(plainLore()));
        saveChanges();
    }

    /** The description that is stored on the item. Players with the resource pack see the one from ItemTooltip. */
    public List<net.minecraft.network.chat.Component> plainLore() {
        TranslationStore<MessageFormat> translationRegistry = Hephaestus.INSTANCE.getTranslationManager().getTranslationRegistry();
        String id = item.getKey().toString().replace(":", ".");
        List<net.minecraft.network.chat.Component> lore = new ArrayList<>();
        if (itemLevel != 0) {
            Component verticalLine = Component.text(" | ", NamedTextColor.DARK_GRAY);
            Component header = Component.translatable("hephaestus.tooltip.level", NamedTextColor.GOLD, Component.text(itemLevel)).append(verticalLine)
                    .append(Component.translatable("hephaestus.item." + id + ".category", TextColor.color(124, 124, 124)))
                    .append(verticalLine)
                    .append(Component.translatable(rarity.getTranslationKey(), rarity.getColor()));
            if (translationRegistry.contains("hephaestus.item." + id + ".category")) {
                lore.add(PaperAdventure.asVanilla(header));
            }
        } else {
            Component header = Component.translatable("hephaestus.item." + id + ".category")
                    .color(rarity.getColor());
            if (translationRegistry.contains("hephaestus.item." + id + ".category")) {
                lore.add(PaperAdventure.asVanilla(header));
            }
        }
        Component flavourText = Component.translatable("hephaestus.item." + id + ".flavour")
                .color(NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false);
        if (!playerAddedFlavourText.isEmpty()) {
            Component advComponent = miniMessage.deserialize(playerAddedFlavourText);
            flavourText = flavourText.append(Component.space()).append(advComponent);
        }
        if (translationRegistry.contains("hephaestus.item." + id + ".flavour")) {
            lore.add(PaperAdventure.asVanilla(flavourText));
        }
        // Orb item preview (color + granted upgrade attribute ranges)
        if (item.isOrbItem()) {
            lore.add(PaperAdventure.asVanilla(Component.empty()));
            // Color line
            lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.upgrade.color", NamedTextColor.DARK_GRAY)
                    .append(item.getOrbColor().displayComponent())));
            Map<String, double[]> ranges = getGrantedRanges();
            if (ranges != null) {
                lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.upgrade.grants", NamedTextColor.DARK_GRAY)));
                ranges.forEach((key, range) -> {
                    boolean negativeRange = range[1] <= 0; // whole range non-positive
                    NamedTextColor numberColor = negativeRange ? NamedTextColor.RED : NamedTextColor.GREEN;
                    String prefix = negativeRange ? "" : "+"; // only prepend + for positive-only ranges
                    boolean single = Math.abs(range[0] - range[1]) < 1e-9;
                    String rangeNumber = single ? formatNumber(range[0]) : (formatNumber(range[0]) + "-" + formatNumber(range[1]));
                    Component line = Component.text("● ", item.getOrbColor().getTextColor())
                            .append(Component.text(prefix + rangeNumber + " ", numberColor))
                            .append(Component.translatable(getAttributeTranslationKey(key), NamedTextColor.GRAY));
                    lore.add(PaperAdventure.asVanilla(line));
                });
            }
            return lore; // Do not render sockets for orb items
        }

        // Base attributes section (always shown if present)
        Map<String, Double> baseAttributes = getBaseAttributes();
        if (reinforcement > 0) {
            lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.tooltip.reinforced", NamedTextColor.GOLD, Component.text(reinforcement))));
        }
        ItemBonus bonus = item.getBonus();
        if (bonus != null) {
            lore.add(PaperAdventure.asVanilla(Component.empty()));
            lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.supplies.kind." + bonus.kind().key(), NamedTextColor.GRAY, Component.text(bonus.minutes()))));
            bonus.attributes().forEach((key, value) -> lore.add(PaperAdventure.asVanilla(
                    Component.text((value < 0 ? "" : "+") + formatNumber(value) + " ", value < 0 ? NamedTextColor.RED : NamedTextColor.GREEN)
                            .append(Component.translatable(getAttributeTranslationKey(key), NamedTextColor.GRAY)))));
        }
        if (!baseAttributes.isEmpty()) {
            lore.add(PaperAdventure.asVanilla(Component.empty()));
            for (String key : baseAttributes.keySet()) {
                double value = baseAttributes.get(key);
                String display = getAttributeTranslationKey(key);
                String numberStr = formatNumber(value);
                boolean negative = value < 0;
                NamedTextColor numberColor = negative ? NamedTextColor.RED : NamedTextColor.GREEN;
                String prefix = negative || key.equals(WEAPON_STRENGTH) ? "" : "+";
                Component line = Component.text(prefix + numberStr + " ", numberColor)
                        .append(Component.translatable(display, NamedTextColor.GRAY));
                lore.add(PaperAdventure.asVanilla(line));
            }
        }

        // Sockets section (equipment only)
        if (hasSockets()) {
            lore.add(PaperAdventure.asVanilla(Component.empty()));
            if (getOrbLimit() > itemLevel) {
                lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.tooltip.orb_limit", NamedTextColor.GRAY, Component.text(getOrbLimit()))));
            }
            if (getRequiredLevel() > itemLevel) {
                lore.add(PaperAdventure.asVanilla(Component.translatable("hephaestus.tooltip.required_level", NamedTextColor.GRAY, Component.text(getRequiredLevel()))));
            }
            for (int i = 0; i < sockets.size(); i++) {
                OrbSocket socket = sockets.get(i);
                if (socket.isEmpty()) {
                    Component emptyLine = Component.text("○ ", socket.getColor().getTextColor())
                            .append(Component.translatable("hephaestus.upgrade.orb.empty_socket", NamedTextColor.DARK_GRAY, socket.getColor().displayComponent()));
                    lore.add(PaperAdventure.asVanilla(emptyLine));
                    continue;
                }
                var values = socket.getInserted().getValues();
                List<String> keys = new ArrayList<>(values.keySet());
                keys.sort(String::compareTo);
                boolean firstAttr = true;
                for (String k : keys) {
                    if (!values.contains(k)) continue;
                    double v = values.getDouble(k).get();
                    String display = getAttributeTranslationKey(k);
                    String numberStr = formatNumber(v);
                    boolean negative = v < 0;
                    NamedTextColor numberColor = negative ? NamedTextColor.RED : NamedTextColor.GREEN;
                    String prefix = negative ? "" : "+";
                    if (firstAttr) {
                        Component line = Component.text("● ", socket.getColor().getTextColor())
                                .append(Component.text(prefix + numberStr + " ", numberColor))
                                .append(Component.translatable(display, NamedTextColor.GRAY));
                        lore.add(PaperAdventure.asVanilla(line));
                        firstAttr = false;
                    } else {
                        Component line = Component.text("  ", NamedTextColor.GRAY) // Needs three spaces here for alignment
                                .append(Component.text(prefix + numberStr + " ", numberColor))
                                .append(Component.translatable(display, NamedTextColor.GRAY));
                        lore.add(PaperAdventure.asVanilla(line));
                    }
                }
                if (firstAttr) { // no attributes rolled
                    lore.add(PaperAdventure.asVanilla(Component.text("● ", socket.getColor().getTextColor())
                            .append(Component.text("<orb>", NamedTextColor.DARK_GRAY))));
                }
            }
        }
        return lore;
    }

    /** Lowest and highest value of every attribute this orb grants at its level, or null if it grants none. */
    public Map<String, double[]> getGrantedRanges() {
        String upgradeId = item.getGrantedUpgradeId();
        if (upgradeId == null || !(item.getPlugin().getLibrary().getUpgrade(upgradeId) instanceof HAttributeModifyingUpgrade upgrade)
                || upgrade.getAttributeDefinition().isEmpty()) {
            return null;
        }
        Map<String, double[]> ranges = new LinkedHashMap<>();
        for (var entry : upgrade.getAttributeDefinition().entrySet()) {
            var key = entry.getKey().unwrapKey();
            if (key.isEmpty()) continue;
            // Exact level or the nearest lower one, like roll() does
            var perLevel = entry.getValue();
            Map<double[], Integer> levelModifiers = perLevel.get(itemLevel);
            if (levelModifiers == null) {
                int best = Integer.MIN_VALUE;
                for (Integer defined : perLevel.keySet()) {
                    if (defined <= itemLevel && defined > best) best = defined;
                }
                levelModifiers = perLevel.get(best);
            }
            if (levelModifiers == null) continue;
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            for (double[] range : levelModifiers.keySet()) {
                if (range.length >= 2) {
                    min = Math.min(min, range[0]);
                    max = Math.max(max, range[1]);
                }
            }
            if (min == Double.POSITIVE_INFINITY) continue;
            ranges.put(key.get().identifier().toString(), new double[]{min, max});
        }
        return ranges;
    }

    public String getPlayerAddedFlavourText() {
        return playerAddedFlavourText;
    }

    private void loadDataFromNBT() {
        if (!stack.has(DataComponents.CUSTOM_DATA)) {
            CompoundTag custom = new CompoundTag();
            custom.putString("hephaestus-id", item.getKey().toString());
            CustomData.set(DataComponents.CUSTOM_DATA, stack, custom);
            return;
        }
        CompoundTag custom = stack.get(DataComponents.CUSTOM_DATA).getUnsafe();

        // Don't overwrite existing hephaestus-id - this preserves the original custom item ID
        if (!custom.contains("hephaestus-id") && item != null) {
            custom.putString("hephaestus-id", item.getKey().toString());
        }

        CompoundTag data = custom.getCompoundOrEmpty("hephaestus-data");
        if (data == null) {
            return;
        }
        Optional<Integer> optLevel = data.getInt("level");
        if (optLevel.isEmpty()) {
            return;
        }
        itemLevel = optLevel.get();
        String rarityStr = data.getString("rarity").orElse(null);
        if (rarityStr != null && !rarityStr.isEmpty()) {
            try {
                rarity = HRarity.valueOf(rarityStr.toUpperCase(Locale.ROOT));
            } catch (Exception ignored) {
            }
        }
        // Data written by an older version or by hand can lack entries or hold another type. The item keeps what it has then
        maxUpgrades = data.getIntOr("maxUpgrades", maxUpgrades);
        reinforcement = data.getIntOr("reinforcement", 0);
        playerAddedName = data.getString("playerAddedName").orElse(playerAddedName);
        playerAddedFlavourText = data.getString("playerAddedFlavourText").orElse(playerAddedFlavourText);
        // Load socket pattern if present
        Optional<ListTag> socketList = data.getList("sockets");
        if (socketList.isPresent()) {
            sockets.clear();
            ListTag list = socketList.get();
            for (int i = 0; i < list.size(); i++) {
                String col = list.getString(i).orElse(null);
                OrbColor oc = OrbColor.fromString(col);
                if (oc != null) sockets.add(new OrbSocket(oc));
            }
        }
        // Load rolled base attributes
        if (data.contains("baseAttributes")) {
            rolledBaseAttributes.clear();
            CompoundTag baseAttrsTag = data.getCompoundOrEmpty("baseAttributes");
            for (String key : baseAttrsTag.keySet()) {
                Optional<Double> valOpt = baseAttrsTag.getDouble(key);
                if (valOpt.isPresent()) {
                    rolledBaseAttributes.put(key, valOpt.get());
                }
            }
        }
        updateFixedAttributes();
        loadUpgradesFromTag(data);
    }

    /** Ordinary vanilla items carry no data of ours, otherwise they would not stack with crafted or mined ones. */
    private boolean isPlainVanilla() {
        if (item == null || !item.isVanilla() || itemLevel != 0 || rarity != HRarity.COMMON || maxUpgrades != 0 || reinforcement != 0
                || !playerAddedName.isEmpty() || !playerAddedFlavourText.isEmpty()
                || !upgrades.isEmpty() || !sockets.isEmpty() || !rolledBaseAttributes.isEmpty()) {
            return false;
        }
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) {
            return true;
        }
        CompoundTag tag = custom.getUnsafe();
        // Items whose file was deleted keep their id, and data of other plugins stays as it is
        return Set.of("hephaestus-id", "hephaestus-data").containsAll(tag.keySet())
                && tag.getString("hephaestus-id").map(item.getKey().toString()::equals).orElse(true);
    }

    public void saveChanges() {
        if (isPlainVanilla()) {
            stack.remove(DataComponents.CUSTOM_DATA);
            return;
        }
        CompoundTag custom = stack.has(DataComponents.CUSTOM_DATA) ? stack.get(DataComponents.CUSTOM_DATA).getUnsafe() : new CompoundTag();

        // Only set hephaestus-id if it doesn't already exist - preserve existing custom item IDs
        if (!custom.contains("hephaestus-id") && item != null) {
            custom.putString("hephaestus-id", item.getKey().toString());
        }

        CompoundTag data = custom.getCompoundOrEmpty("hephaestus-data");
        data.putInt("level", itemLevel);
        data.putString("rarity", rarity.name());
        data.putInt("maxUpgrades", maxUpgrades);
        if (reinforcement > 0) {
            data.putInt("reinforcement", reinforcement);
        }
        if (current) {
            data.putInt(VERSION, version(item, reinforcement));
        }
        data.putString("playerAddedName", playerAddedName == null ? "" : playerAddedName);
        data.putString("playerAddedFlavourText", playerAddedFlavourText == null ? "" : playerAddedFlavourText);
        // Persist sockets
        var list = new net.minecraft.nbt.ListTag();
        for (OrbSocket s : sockets) list.add(net.minecraft.nbt.StringTag.valueOf(s.getColor().name()));
        data.put("sockets", list);
        // Persist rolled base attributes
        CompoundTag baseAttrsTag = new CompoundTag();
        for (Map.Entry<String, Double> entry : rolledBaseAttributes.entrySet()) {
            baseAttrsTag.putDouble(entry.getKey(), entry.getValue());
        }
        data.put("baseAttributes", baseAttrsTag);
        CompoundTag upgradesTag = new CompoundTag();
        saveUpgradesInTag(upgradesTag);
        data.put("upgrades", upgradesTag);
        custom.put("hephaestus-data", data);
        CustomData.set(DataComponents.CUSTOM_DATA, stack, custom);
    }

    private void saveUpgradesInTag(CompoundTag tag) {
        unknownUpgrades.keySet().forEach(key -> tag.put(key, unknownUpgrades.get(key)));
        for (int i = 0; i < upgrades.size(); i++) {
            HRolledUpgrade upgrade = upgrades.get(i);
            String key = upgrade.getId() + "#" + i;
            tag.put(key, upgrade.toNBT());
        }
    }

    private void loadUpgradesFromTag(CompoundTag compoundTag) {
        Optional<CompoundTag> optUpgrades = compoundTag.getCompound("upgrades");
        if (optUpgrades.isEmpty()) {
            return;
        }
        CompoundTag upgradeTag = optUpgrades.get();
        for (String key : upgradeTag.keySet()) {
            String rawId = key;
            int hash = rawId.indexOf('#');
            if (hash != -1) rawId = rawId.substring(0, hash);
            HRolledUpgrade upgrade = HRolledUpgrade.fromNBT(this, upgradeTag.getCompound(key).get());
            if (upgrade != null) {
                upgrades.add(upgrade);
                continue;
            }
            unknownUpgrades.put(key, upgradeTag.get(key));
            item.getPlugin().getLogger().warning("Failed to load upgrade with key " + key + " for item " + item.getKey());
        }
    }

    private void rebuildAttributes() {
        if (item == null) return;
        ItemAttributeModifiers.Builder builder = ItemAttributeModifiers.builder();
        int uniqueCounter = 0; // ensure unique modifier IDs when multiple of same attribute
        // Armor only counts while it is worn, not in a hand.
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        EquipmentSlotGroup slots = equippable != null && equippable.slot().isArmor() ? EquipmentSlotGroup.ARMOR : EquipmentSlotGroup.ANY;
        // Modifier IDs are unique across all equipped items, not just within one item.
        String itemPath = item.getKey().getNamespace() + "/" + item.getKey().getPath() + "/";

        // Add rolled base attributes first
        for (Map.Entry<String, Double> entry : getBaseAttributes().entrySet()) {
            if (entry.getKey().equals(WEAPON_STRENGTH)) {
                for (Identifier power : POWER) {
                    Identifier id = Identifier.parse("hephaestus:" + itemPath + "strength-" + power.getPath());
                    BuiltInRegistries.ATTRIBUTE.get(power).ifPresent(attribute -> builder.add(attribute,
                            new AttributeModifier(id, entry.getValue() / 100 - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL), EquipmentSlotGroup.MAINHAND));
                }
                continue;
            }
            try {
                Identifier rl = Identifier.parse(entry.getKey());
                var holderOpt = BuiltInRegistries.ATTRIBUTE.get(rl);
                if (holderOpt.isEmpty()) continue; // unknown attribute
                String pathPart = "base-" + rl.getNamespace() + "_" + rl.getPath();
                pathPart += "-" + uniqueCounter++;
                Identifier modifierId = Identifier.tryParse("hephaestus:" + itemPath + pathPart.toLowerCase(Locale.ROOT));
                if (modifierId == null) {
                    Hephaestus.INSTANCE.getLogger().warning("Invalid generated modifier id path for base attribute " + entry.getKey() + ": " + pathPart);
                    continue;
                }
                AttributeModifier modifier = new AttributeModifier(modifierId, entry.getValue(), AttributeModifier.Operation.ADD_VALUE);
                builder.add(holderOpt.get(), modifier, HANDLING.contains(entry.getKey()) ? EquipmentSlotGroup.MAINHAND : slots);
            } catch (Exception ignored) {
            }
        }

        // Add upgrade attributes
        for (HRolledUpgrade u : upgrades) {
            if (u.getValues() == null || u.getValues().isEmpty()) continue;
            for (String k : u.getValues().keySet()) {
                double val = u.getValues().getDouble(k).get();
                try {
                    Identifier rl = Identifier.parse(k);
                    var holderOpt = BuiltInRegistries.ATTRIBUTE.get(rl);
                    if (holderOpt.isEmpty()) continue; // unknown attribute
                    String pathPart = u.getId() + "-" + rl.getNamespace() + "_" + rl.getPath() + "-orb";
                    if (u.getSocketIndex() >= 0) {
                        pathPart += "-s" + u.getSocketIndex();
                    }
                    pathPart += "-" + uniqueCounter++;
                    Identifier modifierId = Identifier.tryParse("hephaestus:" + itemPath + pathPart.toLowerCase(Locale.ROOT));
                    if (modifierId == null) {
                        Hephaestus.INSTANCE.getLogger().warning("Invalid generated modifier id path for upgrade " + u.getId() + ": " + pathPart);
                        continue;
                    }
                    AttributeModifier modifier = new AttributeModifier(modifierId, val, AttributeModifier.Operation.ADD_VALUE);
                    builder.add(holderOpt.get(), modifier, slots);
                } catch (Exception ignored) {
                }
            }
        }
        ItemAttributeModifiers modifiers = builder.build();
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers);
        if (item.isVanilla() && modifiers.modifiers().isEmpty()) {
            // Nothing to hide, and the component would keep the item from stacking with ordinary ones
            stack.set(DataComponents.TOOLTIP_DISPLAY, stack.getPrototype().get(DataComponents.TOOLTIP_DISPLAY));
            stack.applyComponents(item.getPatch().forget(type -> type != DataComponents.TOOLTIP_DISPLAY));
            return;
        }
        // Hide the vanilla attribute tooltip since we render our own in the lore
        TooltipDisplay tooltipDisplay = new TooltipDisplay(true, false, new ReferenceLinkedOpenHashSet<>()).withHidden(DataComponents.ATTRIBUTE_MODIFIERS, true);
        stack.set(DataComponents.TOOLTIP_DISPLAY, tooltipDisplay);
    }

    public static HItemStack getFromStack(ItemStack stack) {
        Identifier key;
        Identifier vanillaKey = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!stack.has(DataComponents.CUSTOM_DATA)) {
            key = vanillaKey;
        } else {
            CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).getUnsafe(); // Avoid copy
            Optional<String> optId = tag.getString("hephaestus-id");
            // Fallback to vanilla key if no Hephaestus ID is present
            key = optId.map(Identifier::parse).orElse(vanillaKey);
        }
        HItem item = Hephaestus.INSTANCE.getLibrary().get(key);
        if (item == null) { // If deleted, return vanilla item
            item = Hephaestus.INSTANCE.getLibrary().get(vanillaKey);
        }
        return new HItemStack(item, stack);
    }

    public static HItemStack getFromStack(org.bukkit.inventory.ItemStack stack) {
        return getFromStack(org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack));
    }

    private static String formatNumber(double d) {
        if (Math.abs(d - Math.rint(d)) < 1e-6) {
            return Integer.toString((int) Math.rint(d));
        }
        return String.format("%.2f", d);
    }

    public static String getAttributeTranslationKey(String key) {
        String translation = "hephaestus.attribute." + key.replace(':', '.').replace('.', '_')
                .toLowerCase(Locale.ROOT).replace(" ", "_") +
                ".name";
        translation = translation.replace("minecraft_", "");
        return translation;
    }
}
