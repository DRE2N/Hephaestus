package de.erethon.hephaestus.accessories;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.events.PlayerSelectedCharacterEvent;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.ItemUpdates;
import de.erethon.rhea.Rhea;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Rings and necklaces that a character wears.
 *
 * <p>They are stored on the player entity, so Hecate saves and loads them together with the character's
 * inventory and an item can never end up in both. Loading a character only adds to the stored values, so
 * the container also names its character and data left over from another one is ignored.
 */
public final class Accessories implements Listener {

    private static final String MODIFIER_PREFIX = "accessory/";

    private final Hephaestus plugin;
    private final Rhea rhea;
    private final NamespacedKey storageKey;
    private final NamespacedKey characterKey;

    public Accessories(Hephaestus plugin) {
        this.plugin = plugin;
        this.storageKey = new NamespacedKey(plugin, "accessories");
        this.rhea = new Rhea(plugin);
        this.characterKey = new NamespacedKey(plugin, "character");
    }

    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getCommandMap().register("hephaestus", new AccessoryCommand(this));
    }

    public void close() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            closeMenu(player);
            removeStats(player);
        }
    }

    static Component message(Player player, String key, Component... arguments) {
        Locale locale = player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return GlobalTranslator.render(Component.translatable("hephaestus.accessories." + key, arguments), locale);
    }

    /* Menu */

    public void open(Player player) {
        HCharacter character = usableCharacter(player);
        if (character == null) {
            deny(player, "character_required");
            return;
        }
        Map<AccessorySlot, ItemStack> worn = load(player, character);
        if (worn == null) {
            deny(player, "unavailable");
            return;
        }
        AccessoryMenu menu = new AccessoryMenu(player, character.getCharacterID());
        menu.show(player, worn);
        player.closeDialog();
        player.openInventory(menu.getInventory());
        rhea.enter(player, "accessories", this::open);
    }

    /** The current character, unless combat mode has replaced the hotbar with skills. */
    private HCharacter usableCharacter(Player player) {
        HCharacter character = character(player);
        return character == null || character.getHClass() == null || character.isInCastMode() ? null : character;
    }

    private static HCharacter character(Player player) {
        return Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
    }

    private static AccessoryMenu openMenu(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof AccessoryMenu menu ? menu : null;
    }

    private static void closeMenu(Player player) {
        if (openMenu(player) != null) {
            player.closeInventory();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
                || !(event.getView().getTopInventory().getHolder(false) instanceof AccessoryMenu menu)) {
            return;
        }
        boolean inMenu = event.getRawSlot() < AccessoryMenu.SIZE && event.getRawSlot() >= 0;
        if (!inMenu && !event.isShiftClick() && event.getClick() != ClickType.DOUBLE_CLICK) {
            return;
        }
        event.setCancelled(true);
        if (event.getRawSlot() == AccessoryMenu.BACK_SLOT) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                closeMenu(player);
                rhea.back(player);
            });
            return;
        }
        HCharacter character = usableCharacter(player);
        if (character == null || !character.getCharacterID().equals(menu.character())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> closeMenu(player));
            return;
        }
        Map<AccessorySlot, ItemStack> worn = load(player, character);
        if (worn == null) {
            deny(player, "unavailable");
            return;
        }
        boolean changed;
        if (!inMenu) {
            changed = event.isShiftClick() && equipFromInventory(player, character, worn, event);
        } else {
            AccessorySlot slot = AccessorySlot.atMenuSlot(event.getRawSlot());
            if (slot == null) {
                return;
            }
            if (event.isShiftClick()) {
                changed = returnToInventory(player, worn, slot);
            } else {
                changed = (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)
                        && exchangeWithCursor(player, character, worn, slot);
            }
        }
        if (changed) {
            save(player, character, worn);
            applyStats(player, character, worn);
            menu.show(player, worn);
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_GOLD, 0.8f, 1.3f);
        }
    }

    private boolean equipFromInventory(Player player, HCharacter character, Map<AccessorySlot, ItemStack> worn, InventoryClickEvent event) {
        ItemStack stack = event.getCurrentItem();
        AccessorySlot target = null;
        for (AccessorySlot slot : AccessorySlot.values()) {
            if (slot.accepts(stack) && (target == null || (worn.containsKey(target) && !worn.containsKey(slot)))) {
                target = slot;
            }
        }
        if (target == null || !canWear(player, character, stack)) {
            return false;
        }
        ItemStack previous = worn.get(target);
        if (previous != null && stack.getAmount() > 1) {
            return false;
        }
        worn.put(target, stack.asOne());
        event.setCurrentItem(stack.getAmount() > 1 ? stack.asQuantity(stack.getAmount() - 1) : previous);
        return true;
    }

    private boolean returnToInventory(Player player, Map<AccessorySlot, ItemStack> worn, AccessorySlot slot) {
        ItemStack item = worn.get(slot);
        if (item == null || !player.getInventory().addItem(item.clone()).isEmpty()) {
            return false;
        }
        worn.remove(slot);
        return true;
    }

    private boolean exchangeWithCursor(Player player, HCharacter character, Map<AccessorySlot, ItemStack> worn, AccessorySlot slot) {
        ItemStack cursor = player.getItemOnCursor();
        ItemStack previous = worn.get(slot);
        if (cursor.isEmpty()) {
            if (previous == null) {
                return false;
            }
            worn.remove(slot);
            player.setItemOnCursor(previous);
            return true;
        }
        if (!slot.accepts(cursor)) {
            deny(player, "wrong_slot." + slot.tag());
            return false;
        }
        if (!canWear(player, character, cursor) || (previous != null && cursor.getAmount() > 1)) {
            return false;
        }
        worn.put(slot, cursor.asOne());
        player.setItemOnCursor(cursor.getAmount() > 1 ? cursor.asQuantity(cursor.getAmount() - 1) : previous);
        return true;
    }

    private boolean canWear(Player player, HCharacter character, ItemStack stack) {
        int level = Hephaestus.getStack(stack).getRequiredLevel();
        if (level > character.getLevel()) {
            deny(player, "level", Component.text(level));
            return false;
        }
        if (!allowedByDiscipline(character, stack)) {
            deny(player, "discipline");
            return false;
        }
        return true;
    }

    /** Disciplines without accessory tags can wear everything. */
    private static boolean allowedByDiscipline(HCharacter character, ItemStack stack) {
        Traitline traitline = character.getTraitline();
        Set<String> allowed = traitline == null ? null : traitline.getAccessoryTags();
        return allowed == null || allowed.isEmpty() || !Collections.disjoint(allowed, AccessorySlot.tags(stack));
    }

    private void deny(Player player, String key, Component... arguments) {
        player.sendMessage(message(player, key, arguments).colorIfAbsent(NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof AccessoryMenu
                && event.getRawSlots().stream().anyMatch(slot -> slot < AccessoryMenu.SIZE)) {
            event.setCancelled(true);
        }
    }

    /* Storage */

    /** @return the worn items, or null if they could not be read and must not be overwritten */
    private Map<AccessorySlot, ItemStack> load(Player player, HCharacter character) {
        Map<AccessorySlot, ItemStack> worn = new EnumMap<>(AccessorySlot.class);
        PersistentDataContainer stored = player.getPersistentDataContainer().get(storageKey, PersistentDataType.TAG_CONTAINER);
        if (stored == null || !character.getCharacterID().toString().equals(stored.get(characterKey, PersistentDataType.STRING))) {
            return worn;
        }
        boolean changed = false;
        for (AccessorySlot slot : AccessorySlot.values()) {
            byte[] bytes = stored.get(slotKey(slot), PersistentDataType.BYTE_ARRAY);
            if (bytes == null) {
                continue;
            }
            try {
                ItemStack item = ItemStack.deserializeBytes(bytes);
                ItemStack updated = ItemUpdates.updated(item);
                changed |= updated != item;
                worn.put(slot, updated);
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.WARNING, "Could not read the " + slot.key() + " of character " + character.getCharacterID(), exception);
                return null;
            }
        }
        if (changed) {
            save(player, character, worn);
        }
        return worn;
    }

    private void save(Player player, HCharacter character, Map<AccessorySlot, ItemStack> worn) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        // Stays even when nothing is worn: it has to replace the older value when the character is loaded.
        PersistentDataContainer stored = data.getAdapterContext().newPersistentDataContainer();
        stored.set(characterKey, PersistentDataType.STRING, character.getCharacterID().toString());
        worn.forEach((slot, item) -> stored.set(slotKey(slot), PersistentDataType.BYTE_ARRAY, item.serializeAsBytes()));
        data.set(storageKey, PersistentDataType.TAG_CONTAINER, stored);
    }

    private NamespacedKey slotKey(AccessorySlot slot) {
        return new NamespacedKey(plugin, slot.key());
    }

    /* Stats */

    /** Applies the stats of the worn items again, for example after the character changed. */
    public void refresh(Player player) {
        HCharacter character = character(player);
        Map<AccessorySlot, ItemStack> worn = character == null ? null : load(player, character);
        if (worn == null) {
            removeStats(player);
        } else {
            applyStats(player, character, worn);
        }
    }

    /** @return the worn items of the current character, or null without a usable character */
    public Map<AccessorySlot, ItemStack> worn(Player player) {
        HCharacter character = usableCharacter(player);
        return character == null ? null : load(player, character);
    }

    /** Replaces everything that is worn. The caller takes care of the old items. */
    public void wear(Player player, Map<AccessorySlot, ItemStack> worn) {
        HCharacter character = usableCharacter(player);
        if (character == null) {
            return;
        }
        closeMenu(player);
        save(player, character, worn);
        applyStats(player, character, worn);
    }

    private void applyStats(Player player, HCharacter character, Map<AccessorySlot, ItemStack> worn) {
        removeStats(player);
        worn.forEach((slot, item) -> {
            ItemAttributeModifiers modifiers = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (modifiers == null || !allowedByDiscipline(character, item)) {
                return;
            }
            int index = 0;
            for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                AttributeInstance instance = player.getAttribute(entry.attribute());
                if (instance == null) {
                    continue;
                }
                // Two equal rings have the same modifier keys, so every slot needs its own.
                instance.addTransientModifier(new AttributeModifier(
                        new NamespacedKey(plugin, MODIFIER_PREFIX + slot.key() + "/" + index++),
                        entry.modifier().getAmount(), entry.modifier().getOperation(), EquipmentSlotGroup.ANY));
            }
        });
    }

    private void removeStats(Player player) {
        for (Attribute attribute : Registry.ATTRIBUTE) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance == null) {
                continue;
            }
            for (AttributeModifier modifier : List.copyOf(instance.getModifiers())) {
                NamespacedKey key = modifier.getKey();
                if (key.getNamespace().equals(storageKey.getNamespace()) && key.getKey().startsWith(MODIFIER_PREFIX)) {
                    instance.removeModifier(modifier);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onCharacterSelected(PlayerSelectedCharacterEvent event) {
        closeMenu(event.getPlayer());
        refresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onRespawn(PlayerRespawnEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null) {
                refresh(player);
            }
        });
    }

    /** Jewellery drops like armour. Hecate decides at the same priority, but earlier, whether items are kept. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    private void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        HCharacter character = character(player);
        if (event.getKeepInventory() || character == null) {
            return;
        }
        Map<AccessorySlot, ItemStack> worn = load(player, character);
        if (worn == null || worn.isEmpty()) {
            return;
        }
        closeMenu(player);
        for (ItemStack item : worn.values()) {
            if (!item.containsEnchantment(Enchantment.VANISHING_CURSE)) {
                event.getDrops().add(item);
            }
        }
        worn.clear();
        save(player, character, worn);
        removeStats(player);
    }
}
