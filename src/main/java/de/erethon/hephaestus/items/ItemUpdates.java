package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.utils.CharacterInventory;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import net.minecraft.core.component.DataComponents;
import org.bukkit.Bukkit;
import org.bukkit.block.DoubleChest;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Queue;
import java.util.Set;
import java.util.logging.Level;

/**
 * Brings existing items up to date after their file changed, as soon as a player gets hold of them: when they join, and
 * whenever something enters their inventory, no matter from where. Only a number is compared for most items. Those
 * that have to be built again wait for their turn, a few each tick.
 */
public final class ItemUpdates implements Listener {

    private static final long NANOS_PER_TICK = 2_000_000;

    private final Hephaestus plugin;
    private final Set<Player> waiting = new LinkedHashSet<>();
    private final Queue<Inventory> containers = new ArrayDeque<>();

    public ItemUpdates(Hephaestus plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::work, 1, 1);
    }

    /** After the files were loaded again. */
    public void checkEveryone() {
        waiting.addAll(Bukkit.getOnlinePlayers());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onSlotChange(PlayerInventorySlotChangeEvent event) {
        if (isOutdated(event.getNewItemStack())) {
            waiting.add(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onOpen(InventoryOpenEvent event) {
        InventoryHolder holder = event.getInventory().getHolder(false);
        if ((holder instanceof BlockInventoryHolder || holder instanceof DoubleChest) && !containers.contains(event.getInventory())) {
            containers.add(event.getInventory());
        }
    }

    private void work() {
        long end = System.nanoTime() + NANOS_PER_TICK;
        while (!containers.isEmpty()) {
            if (!update(containers.peek(), end)) {
                return;
            }
            containers.remove();
        }
        for (Iterator<Player> players = waiting.iterator(); players.hasNext(); ) {
            Player player = players.next();
            // Borrowed items go back to where they came from, the real ones can wait for that
            if (player.isConnected() && !CharacterInventory.isReal(player)) {
                continue;
            }
            if (player.isConnected() && !update(player.getInventory(), end)) {
                return;
            }
            players.remove();
        }
    }

    /** @return false if there was not enough time for everything */
    private boolean update(Inventory inventory, long end) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!isOutdated(item)) {
                continue;
            }
            if (System.nanoTime() > end) {
                return false;
            }
            inventory.setItem(slot, updated(item));
        }
        return true;
    }

    private static boolean isOutdated(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        net.minecraft.world.item.ItemStack vanilla = CraftItemStack.unwrap(stack);
        HItem item = Hephaestus.getItem(vanilla);
        return item != null && (replacement(item, vanilla) != null || HItemStack.isOutdated(item, vanilla));
    }

    /** The item itself if it is up to date, or a new one that replaces it. */
    public static ItemStack updated(ItemStack stack) {
        if (!isOutdated(stack)) {
            return stack;
        }
        net.minecraft.world.item.ItemStack vanilla = CraftItemStack.unwrap(stack);
        HItem item = Hephaestus.getItem(vanilla);
        try {
            HItem ours = replacement(item, vanilla);
            return ours != null ? ours.createStack(stack.getAmount()).getBukkitStack()
                    : CraftItemStack.asBukkitMirror(HItemStack.refreshed(item, vanilla));
        } catch (RuntimeException exception) {
            Hephaestus.INSTANCE.getLogger().log(Level.WARNING, "Could not bring an item up to date: " + item.getKey(), exception);
            return stack;
        }
    }

    /** Our version of a vanilla material, or null. Named ones are keepsakes. */
    private static HItem replacement(HItem item, net.minecraft.world.item.ItemStack stack) {
        if (!item.isVanilla() || stack.has(DataComponents.CUSTOM_NAME)) {
            return null;
        }
        String id = item.getKey().toString();
        String ours = Materials.ours(id);
        return ours.equals(id) ? null : Hephaestus.getItem(ours);
    }
}
