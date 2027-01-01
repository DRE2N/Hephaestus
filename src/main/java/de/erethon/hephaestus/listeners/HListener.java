package de.erethon.hephaestus.listeners;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.events.HItemEquipEvent;
import de.erethon.hephaestus.events.HItemUnequipEvent;
import de.erethon.hephaestus.items.Grindstone;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.jobs.HJob;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.jobs.crafting.gui.CraftingStationGUI;
import de.erethon.hephaestus.refining.RefiningConfig;
import de.erethon.hephaestus.refining.RefiningMenu;
import de.erethon.hephaestus.utils.HUpgradeResult;
import de.erethon.papyrus.events.ContainerLoadEvent;
import de.erethon.papyrus.events.PlayerInventoryLoadEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.PlayerInventory;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public class HListener implements Listener {

    public HListener(Hephaestus plugin) {
    }

    @EventHandler
    private void onPlayerInventoryLoad(PlayerInventoryLoadEvent event) {
        Player player = (Player) event.player.getBukkitEntity();
        for (ItemStack item : event.items) {
            if (item.isEmpty()) {
                continue;
            }
            onItemLoad(item);
        }
        if (event.equipment == null) { // A player might have no equipment
            return;
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack item = event.equipment.get(slot);
            if (item.isEmpty()) {
                continue;
            }
            onItemLoad(item);
        }
    }

    @EventHandler
    private void onContainerLoad(ContainerLoadEvent event){
        for (ItemStack item : event.stacks) {
            if (item.isEmpty()) {
                continue;
            }
            onItemLoad(item);
        }
    }

    @EventHandler
    private void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (event.getItem().getItemStack().getType() == org.bukkit.Material.AIR) {
            return;
        }
        onItemLoad(event.getItem().getItemStack());
    }

    @EventHandler
    private void onDrop(EntityDropItemEvent event) {
        HItem item = Hephaestus.getItem(event.getItemDrop().getItemStack());
        if (item != null && item.hasDropActions()) {
            item.runDropActions(Hephaestus.getStack(event.getItemDrop().getItemStack()), event);
        }
    }

    @EventHandler
    private void onEquipmentChange(PlayerArmorChangeEvent event) {
        org.bukkit.inventory.ItemStack oldItem = event.getOldItem();
        org.bukkit.inventory.ItemStack newItem = event.getNewItem();
        // Unequipping
        if (newItem.getType() == org.bukkit.Material.AIR) {
            HItem item = Hephaestus.getItem(oldItem);
            if (item == null) {
                return;
            }
            if (item.hasUnequipActions()) {
                item.runUnequipActions(Hephaestus.getStack(oldItem), event);
            }
            new HItemUnequipEvent(item, event.getPlayer(), event).callEvent();
            return;
        }
        // A damaged item is a different item, filter it out
        if (newItem.matchesWithoutData(oldItem, Collections.singleton(DataComponentTypes.DAMAGE))) {
            return;
        }
        // Equipping
        HItem item = Hephaestus.getItem(newItem);
        if (item == null) {
            return;
        }
        if (item.hasEquipActions()) {
            item.runEquipActions(Hephaestus.getStack(newItem), event);
        }
        new HItemEquipEvent(item, event.getPlayer(), event).callEvent();
    }

    @EventHandler
    private void onInteract(PlayerInteractEvent event) {
        handleJobCraftingBlockInteraction(event);

        if (!(event.hasItem() && event.getItem() != null)) {
            return;
        }
        if (event.getItem() == null) {
            return;
        }
        HItem item = Hephaestus.getItem(event.getItem());
        if (item == null) {
            return;
        }
        boolean castsSpells = event.getAction().isRightClick() && item.hasRightClickSpells();
        if (castsSpells || item.hasInteractActions()) {
            HItemStack stack = Hephaestus.getStack(event.getItem());
            item.runInteractActions(stack, event);
            if (castsSpells) {
                item.runRightClickSpells(event.getPlayer(), stack);
            }
        }

        // Handle grindstone interaction
        if (event.getAction().isRightClick() && event.getClickedBlock() != null) {
            Grindstone grindstone = Grindstone.fromBlock(event.getClickedBlock());
            if (grindstone != null) {
                event.setCancelled(true);
                if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
                    grindstone.onRightClick(event.getPlayer(), event.getItem());
                }
            } else if (event.getClickedBlock().getType() == Material.SMOKER) {
                event.setCancelled(true);
            }
        }

    }

    private void handleJobCraftingBlockInteraction(PlayerInteractEvent event) {
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND
                || !event.getAction().isRightClick()
                || event.getClickedBlock() == null) {
            return;
        }

        Material blockType = event.getClickedBlock().getType();
        if (blockType == Material.BEDROCK) {
            return; // Bedrock is used as a placeholder for "no crafting block" in jobs, so ignore it
        }
        boolean isCraftingBlock = Hephaestus.INSTANCE.getJobManager().getAllJobs().stream()
                .anyMatch(job -> job.getCraftingBlock() == blockType);
        RefiningConfig refining = Hephaestus.INSTANCE.getRefining().config();
        boolean isRefiningBlock = !isCraftingBlock && blockType.getKey().toString().equals(refining.block());
        if (!isCraftingBlock && !isRefiningBlock) {
            return;
        }

        HCharacter character = JobCharacterBridgeUtil.getCharacter(event.getPlayer());
        if (character == null) {
            return;
        }

        event.setCancelled(true);
        Player player = event.getPlayer();
        Hephaestus.INSTANCE.getJobManager().getCharacterJob(character.getCharacterID()).thenAccept(job -> {
            Bukkit.getScheduler().runTask(Hephaestus.INSTANCE, () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (isRefiningBlock) {
                    openRefining(player, job, refining.workers());
                } else if (job != null && job.getCraftingBlock() == blockType) {
                    new CraftingStationGUI(Hephaestus.INSTANCE, player).open();
                } else {
                    player.sendMessage(MenuStyle.message(player, "crafting.station."
                            + (job == null ? "job_required" : "other_block")).color(NamedTextColor.RED));
                }
            });
        });
    }

    private static void openRefining(Player player, HJob job, Set<String> workers) {
        if (job != null && workers.contains(job.getId())) {
            new RefiningMenu(Hephaestus.INSTANCE, player).open();
            return;
        }
        List<Component> names = Hephaestus.INSTANCE.getJobManager().getAllJobs().stream()
                .filter(known -> workers.contains(known.getId())).map(HJob::getTranslatableName).toList();
        player.sendMessage(MenuStyle.message(player, "refining.job_required", Component.join(JoinConfiguration.commas(true), names))
                .color(NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        boolean creative = event instanceof InventoryCreativeEvent;
        if (!creative && event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
        if (!holdsRealItems(event.getClickedInventory())) return;
        org.bukkit.inventory.ItemStack cursor = event.getCursor();
        org.bukkit.inventory.ItemStack current = event.getCurrentItem();
        if (cursor == null || current == null || cursor.isEmpty() || current.isEmpty()) return;
        HItem heldItem = Hephaestus.getItem(cursor);
        HItem clickedItem = Hephaestus.getItem(current);
        if (heldItem == null || clickedItem == null) return;
        // Works both ways: the orb onto the gear or the gear onto the orb
        boolean orbHeld = heldItem.isOrbItem();
        if (orbHeld == clickedItem.isOrbItem()) {
            if (heldItem == clickedItem && !cursor.isSimilar(current)) {
                // Reading them brings their data up to date, so old ones still stack with new ones
                Hephaestus.getStack(cursor);
                Hephaestus.getStack(current);
            }
            return;
        }
        HItemStack held = Hephaestus.getStack(cursor);
        HItemStack clicked = Hephaestus.getStack(current);
        HItemStack orb = orbHeld ? held : clicked;
        HItemStack target = orbHeld ? clicked : held;
        if (!target.hasSockets()) {
            if (target.getItem().hasBaseAttributes()
                    || target.getItem().getTags().stream().anyMatch(tag -> tag.startsWith("equipment."))) {
                player.sendMessage(Component.translatable("hephaestus.upgrade.orb.no_sockets", NamedTextColor.RED));
                if (!creative) resendInventory(player);
            }
            return;
        }
        if (creative) {
            insertAfterCreativeSwap(player, event.getClickedInventory(), event.getSlot(), current.clone(), cursor.clone(), target, orb);
            return;
        }
        event.setCancelled(true);
        if (!insertOrb(player, target, orb)) {
            resendInventory(player);
            return;
        }
        org.bukkit.inventory.ItemStack orbsLeft = (orbHeld ? cursor : current).clone();
        orbsLeft.setAmount(orbsLeft.getAmount() - 1);
        event.setCursor(orbHeld ? orbsLeft : target.getBukkitStack());
        event.setCurrentItem(orbHeld ? target.getBukkitStack() : orbsLeft);
    }

    /** The client has already swapped both items on its own, so it gets everything again once the click is over. */
    private static void resendInventory(Player player) {
        Bukkit.getScheduler().runTask(Hephaestus.INSTANCE, () -> {
            if (player.isOnline()) {
                player.updateInventory();
            }
        });
    }

    private static boolean insertOrb(Player player, HItemStack target, HItemStack orb) {
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        // The item would become too strong for the player's own character
        if (character != null && character.getLevel() >= target.getRequiredLevel() && orb.getItemLevel() > character.getLevel()) {
            player.sendMessage(Component.translatable("hephaestus.upgrade.orb.character_level", NamedTextColor.RED, Component.text(orb.getItemLevel())));
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
            return false;
        }
        HUpgradeResult result = target.insertOrb(orb);
        if (result != HUpgradeResult.SUCCESS) {
            player.sendMessage(target.describeOrbFailure(result, orb).color(NamedTextColor.RED));
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
            return false;
        }
        player.sendMessage(Component.translatable("hephaestus.upgrade.orb.inserted", NamedTextColor.GREEN));
        player.playSound(player.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 0.6f, 1.4f);
        return true;
    }

    /**
     * The creative inventory runs on the client and only reports the new content of a slot. Swapping two slots with
     * a number key looks the same at first, but then the replaced item turns up in another slot right after.
     * The replaced item stays on the cursor of the client, which the server cannot change.
     */
    private static void insertAfterCreativeSwap(Player player, Inventory inventory, int slot, org.bukkit.inventory.ItemStack replaced,
                                                org.bukkit.inventory.ItemStack placed, HItemStack target, HItemStack orb) {
        long before = countStacks(inventory, replaced);
        Bukkit.getScheduler().runTaskLater(Hephaestus.INSTANCE, () -> {
            if (!player.isOnline() || !placed.equals(inventory.getItem(slot)) || countStacks(inventory, replaced) != before - 1) {
                return;
            }
            if (insertOrb(player, target, orb)) {
                inventory.setItem(slot, target.getBukkitStack());
            }
        }, 2);
    }

    private static long countStacks(Inventory inventory, org.bukkit.inventory.ItemStack stack) {
        return Arrays.stream(inventory.getContents()).filter(stack::equals).count();
    }

    /** Menus show items that the player does not own, those must not take part in socketing. */
    private static boolean holdsRealItems(Inventory inventory) {
        return inventory instanceof PlayerInventory
                || inventory != null && (inventory.getHolder(false) instanceof BlockInventoryHolder
                || inventory.getHolder(false) instanceof DoubleChest);
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        Grindstone.forget(event.getPlayer().getUniqueId());
    }

    /** Reading an item also brings its data up to date. */
    private void onItemLoad(ItemStack item) {
        HItemStack.getFromStack(item);
    }

    private void onItemLoad(org.bukkit.inventory.ItemStack item) {
        HItemStack.getFromStack(item);
    }

}
