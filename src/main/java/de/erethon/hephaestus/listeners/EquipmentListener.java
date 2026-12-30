package de.erethon.hephaestus.listeners;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.classes.HClass;
import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.data.HPlayer;
import de.erethon.hecate.events.CombatModeReason;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.accessories.AccessorySlot;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.sets.EquipmentSet;
import de.erethon.papyrus.events.ItemModifierAddEvent;
import de.erethon.spellbook.api.TraitData;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.Material;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MainHand;

import java.util.Collections;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;

public class EquipmentListener implements Listener {

    private final Hephaestus plugin = Hephaestus.INSTANCE;

    private final HashMap<UUID, Integer> lastMessageTicks = new HashMap<>();
    private Checked lastCheck;
    private boolean lastCheckAllowed;

    @EventHandler
    private void onEquip(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        HCharacter hCharacter = getCharacterFromPlayer(player);
        if (hCharacter == null) {
            return;
        }
        HClass hClass = hCharacter.getHClass();
        if (hClass == null) {
            return;
        }
        if (event.getSlotType() != InventoryType.SlotType.ARMOR) {
            if ((event.getClick() == ClickType.SHIFT_LEFT || event.getClick() == ClickType.SHIFT_RIGHT)
                    && !AccessorySlot.isAccessory(event.getCurrentItem())) {
                if (!canUse(event.getCurrentItem(), player, hCharacter)) {
                    sendMessageIfNotRecently(player, "<red>You cannot equip this item!");
                    event.setCancelled(true);
                }
                return;
            }
            return;
        }
        // Taking armor off is always allowed, only the item that would be put on matters
        ItemStack equipped = switch (event.getClick()) {
            case LEFT, RIGHT, CREATIVE -> event.getCursor();
            case NUMBER_KEY -> player.getInventory().getItem(event.getHotbarButton());
            case SWAP_OFFHAND -> player.getInventory().getItemInOffHand();
            default -> null;
        };
        if (equipped != null && !equipped.isEmpty() && !canUse(equipped, player, hCharacter)) {
            sendMessageIfNotRecently(player, "<red>You cannot equip this item!");
            event.setCancelled(true);
            player.updateInventory();
        }
    }

    // Right-clicking an armor item
    @EventHandler
    private void onInteract(PlayerInteractEvent event) {
        if (!event.hasItem()) {
            return;
        }
        if (!event.getAction().isRightClick()) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || AccessorySlot.isAccessory(event.getItem())) {
            return;
        }
        Player player = event.getPlayer();
        HCharacter hCharacter = getCharacterFromPlayer(player);
        if (hCharacter == null) {
            return;
        }
        HClass hClass = hCharacter.getHClass();
        if (hClass == null) {
            return;
        }
        if (!canUse(event.getItem(), player, hCharacter)) {
            sendMessageIfNotRecently(player, "<red>You cannot equip this item!");
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler
    private void onArmorChange(PlayerArmorChangeEvent event) {
        if (event.getNewItem().matchesWithoutData(event.getOldItem(), Set.of(DataComponentTypes.DAMAGE))) {
            return;
        }
        HItem item = Hephaestus.getItem(event.getNewItem());
        if (item == null) {
            return;
        }
        Player player = event.getPlayer();
        HCharacter hCharacter = getCharacterFromPlayer(player);
        if (hCharacter == null) {
            return;
        }
        HClass hClass = hCharacter.getHClass();
        if (hClass == null) {
            return;
        }
        Set<String> configuredTags = item.getTags();
        if (configuredTags == null || configuredTags.isEmpty()) {
            return;
        }
        Set<String> itemTags = new java.util.HashSet<>(configuredTags);
        itemTags.removeIf(tag -> !tag.startsWith("equipmentset."));
        // we do not support multiple tags for equipment sets
        if (itemTags.size() != 1) {
            return;
        }
        String tag = itemTags.iterator().next();
        int taggedItems = 0;
        for (ItemStack armorItem : player.getEquipment().getArmorContents()) {
            if (armorItem == null || armorItem.getType() == Material.AIR) {
                continue;
            }
            HItem armor = Hephaestus.getItem(armorItem);
            if (armor == null) {
                continue;
            }
            Set<String> armorTags = armor.getTags();
            if (armorTags != null && armorTags.contains(tag)) {
                taggedItems++;
            }
        }
        EquipmentSet equipmentSet = plugin.getEquipmentManager().getEquipmentSet(tag);
        if (equipmentSet == null) {
            return;
        }
        Set<TraitData> effects = equipmentSet.effects().get(taggedItems);
        if (effects == null || effects.isEmpty()) {
            return;
        }
        for (TraitData effect : effects) {
            if (player.hasTrait(effect)) {
                continue;
            }
            player.addTrait(effect);
        }
    }

    @EventHandler
    private void onDispenseArmor(BlockDispenseArmorEvent event) {
        if (!(event.getTargetEntity() instanceof Player player)) {
            return;
        }
        HCharacter hCharacter = getCharacterFromPlayer(player);
        if (hCharacter == null) {
            return;
        }
        HClass hClass = hCharacter.getHClass();
        if (hClass == null) {
            return;
        }
        if (!canUse(event.getItem(), player, hCharacter)) {
            sendMessageIfNotRecently(player, "<red>You cannot equip this item!");
            event.setCancelled(true);
        }
    }

    @EventHandler
    private void onAttributeApply(ItemModifierAddEvent event)  {
        if (!(event.getLivingEntity() instanceof Player player)) {
            return;
        }
        HCharacter hCharacter = getCharacterFromPlayer(player);
        if (hCharacter == null) {
            return;
        }
        // This comes once for every attribute of the item
        ItemStack item = event.getItemStack();
        net.minecraft.world.item.ItemStack stack = CraftItemStack.unwrap(item);
        Checked check = new Checked(plugin.getServer().getCurrentTick(), stack, stack.get(DataComponents.CUSTOM_DATA), Hephaestus.getItem(stack),
                hCharacter, hCharacter.getLevel(), hCharacter.getTraitline());
        if (!check.sameAs(lastCheck)) {
            // Accessories only work in their own slot, not in the hand
            lastCheckAllowed = !AccessorySlot.isAccessory(item) && canUse(item, player, hCharacter);
            lastCheck = check;
        }
        if (!lastCheckAllowed) {
            event.setCancelled(true);
        }
    }

    /** Everything that decides whether an item works for a character. */
    private record Checked(int tick, net.minecraft.world.item.ItemStack stack, CustomData data, HItem item,
                           HCharacter character, int level, Traitline traitline) {

        /** The same objects, as comparing their content would take longer than checking again. */
        private boolean sameAs(Checked other) {
            return other != null && tick == other.tick && stack == other.stack && data == other.data && item == other.item
                    && character == other.character && level == other.level && traitline == other.traitline;
        }
    }

    private boolean canEquipLevel(Player player, HItem item, ItemStack stack, HCharacter character) {
        int characterLevel = character.getLevel();
        int itemLevel = HItemStack.requiredLevel(item, CraftItemStack.unwrap(stack));
        if (itemLevel > characterLevel) {
            sendMessageIfNotRecently(player, "<red>You need to be character level <gold>" + itemLevel + "</gold> to equip this item!");
            Hints.show(player, Hint.ITEM_REQUIREMENT);
            return false;
        }
        return true;
    }

    /** Whether archetype, discipline and level of the character fit the item. Tells the player if not. */
    private boolean canUse(ItemStack stack, Player player, HCharacter hCharacter) {
        HItem item = Hephaestus.getItem(stack);
        if (item == null) {
            return true; // Not a hitem, so we don't care
        }
        if (item.isOrbItem()) {
            return true; // Orbs are put into gear and never worn, so class and level do not matter for them
        }
        Set<String> itemTags = item.getTags();
        Set<String> armorTags = hCharacter.getTraitline().getArmorTags();
        boolean canUse = itemTags == null || armorTags == null || itemTags.isEmpty() || armorTags.isEmpty();
        if (itemTags == null || armorTags == null) {
            sendMessageIfNotRecently(player, "<red>You cannot use this item!");
            return canUse;
        }
        if (itemTags.contains("equipment.armor")) {
            for (String tag : itemTags) {
                if (armorTags.contains(tag)) {
                    canUse = true;
                    break;
                }
            }
        }
        if (!canUse && itemTags.contains("equipment.weapon")) {
            Set<String> tags = hCharacter.getTraitline().getWeaponTags();
            for (String tag : itemTags) {
                if (tags.contains(tag)) {
                    canUse = true;
                    break;
                }
            }
        }
        if (!canUse && itemTags.contains("equipment.accessory")) {
            Set<String> tags = hCharacter.getTraitline().getAccessoryTags();
            for (String tag : itemTags) {
                if (tags.contains(tag)) {
                    canUse = true;
                    break;
                }
            }
        }
        if (!canUse) {
            sendMessageIfNotRecently(player, "<red>Your archetype or discipline cannot use this item!");
            Hints.show(player, Hint.ITEM_REQUIREMENT);
        }
        return canEquipLevel(player, item, stack, hCharacter) && canUse;
    }

    private HCharacter getCharacterFromPlayer(Player player) {
        Hecate hecate = Hecate.getInstance();
        HPlayer hPlayer = hecate.getDatabaseManager().getHPlayer(player);
        return hPlayer.getSelectedCharacter();
    }

    @EventHandler
    public void onModeSwitch(PlayerSwapHandItemsEvent event) {
        Hecate hecate = Hecate.getInstance();
        // The OffHandItem is the item that WOULD BE in the offhand if the event is not cancelled. Thanks Spigot for great method naming!
        HCharacter hCharacter = hecate.getDatabaseManager().getCurrentCharacter(event.getPlayer());
        if (hCharacter == null) {
            return;
        }
        // Whatever is in the hand, the way out is always open
        if (hCharacter.isInCastMode()) {
            hCharacter.switchCastMode(CombatModeReason.HOTKEY, false);
            event.setCancelled(true);
            return;
        }
        // Admin mode, with any stick
        if (event.getOffHandItem().getType() == Material.STICK && event.getPlayer().hasPermission("hecate.castmode.adminbypass")) {
            hCharacter.switchCastMode(CombatModeReason.HOTKEY, true);
            event.setCancelled(true);
            return;
        }
        HItemStack offHandItem = HItemStack.getFromStack(event.getOffHandItem());
        if (offHandItem == null || offHandItem.getItem() == null) {
            return;
        }
        if (!canUse(event.getOffHandItem(), event.getPlayer(), hCharacter)) {
            event.setCancelled(true);
            return;
        }
        if (!Collections.disjoint(offHandItem.getItem().getTags(), hCharacter.getTraitline().getWeaponTags())) {
            hCharacter.switchCastMode(CombatModeReason.HOTKEY, true);
            event.setCancelled(true);
            return;
        }
    }

    @EventHandler
    private void onWeaponBreak(PlayerItemBreakEvent event) {
        Player player = event.getPlayer();
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        if (character == null || !character.isInCastMode() || !event.getBrokenItem().equals(player.getInventory().getItemInMainHand())) {
            return;
        }
        character.breakWeapon(item -> isWeaponFor(item, character));
    }

    private static boolean isWeaponFor(ItemStack stack, HCharacter character) {
        HItem item = Hephaestus.getItem(stack);
        return item != null && item.getTags() != null && character.getTraitline() != null
                && !Collections.disjoint(item.getTags(), character.getTraitline().getWeaponTags())
                && HItemStack.requiredLevel(item, CraftItemStack.unwrap(stack)) <= character.getLevel();
    }

    // Some of these events are rather spammy, so we limit how often we send messages
    private void sendMessageIfNotRecently(Player player, String message) {
        int currentTick = plugin.getServer().getCurrentTick();
        UUID playerId = player.getUniqueId();
        if (lastMessageTicks.containsKey(playerId)) {
            int lastTick = lastMessageTicks.get(playerId);
            if (currentTick - lastTick < 200) {
                return;
            }
        }
        player.sendRichMessage(message);
        lastMessageTicks.put(playerId, currentTick);
    }


}
