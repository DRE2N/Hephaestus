package de.erethon.hephaestus.menu;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.utils.CharacterInventory;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import de.erethon.rhea.Rhea;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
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
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * A painted 6 row menu with a back arrow in the first slot and, if wanted, a list that turns pages. It only
 * shows things: every click is cancelled, so no item ever lives in the window. Menus that take an item keep it
 * themselves and give it back in closed().
 */
public abstract class PaintedMenu implements InventoryHolder, Listener {

    protected static final int SIZE = 54;
    protected static final int BACK_SLOT = 0;
    protected static final int LIST_START = 9;
    protected static final int PER_PAGE = 36;
    protected static final int PREVIOUS_SLOT = 45;
    protected static final int INFO_SLOT = 49;
    protected static final int NEXT_SLOT = 53;

    private static Rhea rhea;

    /** Something in the list and what a click on it does. */
    protected record Entry(ItemStack icon, Consumer<ClickType> action) {
        public Entry {
        }
    }

    protected final Hephaestus plugin;
    protected final Player player;
    private final String route;
    private Inventory inventory;
    private boolean listening;
    private boolean busy;
    private List<Entry> entries = List.of();
    private int page;

    protected PaintedMenu(Hephaestus plugin, Player player, String route) {
        this.plugin = plugin;
        this.player = player;
        this.route = route;
    }

    /** Opens the menu with current data. */
    public abstract void open();

    /** Puts the icons around the list into the empty window. */
    protected abstract void decorate(Inventory inventory);

    /** Handles a click on anything but the arrow, the list and its page buttons. */
    protected abstract void click(int slot, ClickType type);

    /** Whether players can move the items in their own inventory while the menu is open. */
    protected boolean inventoryUsable() {
        return false;
    }

    /** Handles a shift click on an item in the inventory, if that is usable. */
    protected void shiftOwn(int slot) {
    }

    /** Called once the window is gone, but not when the menu replaces it with another one of its own. */
    protected void closed() {
    }

    /* Window */

    /** Opens the window. The panel and the marker are part of its title, so changing them needs a new one. */
    protected final void show(String panel, Component title, int marked) {
        inventory = Bukkit.createInventory(this, SIZE, MenuStyle.title(panel, title, marked));
        draw();
        if (!listening) {
            listening = true;
            Bukkit.getPluginManager().registerEvents(this, plugin);
        }
        player.closeDialog();
        player.openInventory(inventory);
        rhea().enter(player, route, clicked -> open());
    }

    protected final void draw() {
        inventory.clear();
        inventory.setItem(BACK_SLOT, MenuStyle.icon("accessory/back", MenuStyle.message(player, "accessories.back"), List.of()));
        page = Math.clamp(page, 0, Math.max(0, (entries.size() - 1) / PER_PAGE));
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < entries.size(); i++) {
            inventory.setItem(LIST_START + i, entries.get(page * PER_PAGE + i).icon());
        }
        if (page > 0) {
            inventory.setItem(PREVIOUS_SLOT, MenuStyle.icon("crafting/previous", MenuStyle.message(player, "menu.previous"), List.of()));
        }
        if (hasNextPage()) {
            inventory.setItem(NEXT_SLOT, MenuStyle.icon("crafting/next", MenuStyle.message(player, "menu.next"), List.of()));
        }
        decorate(inventory);
    }

    private boolean hasNextPage() {
        return (page + 1) * PER_PAGE < entries.size();
    }

    protected final void list(List<Entry> entries) {
        this.entries = new ArrayList<>(entries);
    }

    protected final void firstPage() {
        page = 0;
    }

    protected final boolean isOpen() {
        return inventory != null && player.getOpenInventory().getTopInventory().getHolder(false) == this;
    }

    /** Opens another window that leads back to this one. */
    protected final void leadTo(Runnable open) {
        rhea().clicked(player);
        open.run();
    }

    protected final void goBack() {
        player.closeInventory();
        rhea().back(player);
    }

    private Rhea rhea() {
        if (rhea == null) {
            rhea = new Rhea(plugin);
        }
        return rhea;
    }

    /* Data */

    /** Passes loaded data on, on the main thread and only while the menu is still open. */
    protected final <T> void load(CompletableFuture<T> future, Consumer<T> use) {
        future.whenComplete((value, error) -> sync(() -> {
            if (error != null) {
                failed(error);
            } else if (isOpen()) {
                use.accept(value);
            }
        }));
    }

    /**
     * Runs something that moves items or money. Clicks do nothing until it is done.
     *
     * @param what what the player trades for how much, for the log
     * @param use  called on the main thread, even if the menu was closed meanwhile or the server stops. Gets null
     *             after an error. The trade may have happened then, so nothing may be given back
     */
    protected final <T> void trade(Supplier<String> what, CompletableFuture<T> future, Consumer<T> use) {
        busy = true;
        Supplier<String> who = () -> player.getName() + " (" + player.getUniqueId() + "): " + what.get();
        plugin.getPendingTrades().add(who, future, (value, error) -> {
            busy = false;
            if (UnknownOutcomeException.is(error)) {
                plugin.getLogger().log(Level.SEVERE, "This may or may not have happened, so nothing was handed out or given back. " + who.get(), error);
                player.sendMessage(MenuStyle.message(player, "menu.unknown").color(MenuStyle.BAD_COLOR));
            } else if (error != null) {
                failed(error);
            }
            use.accept(value);
        });
    }

    /** Tells the player if the things in their inventory are not their own, so nothing may leave or change. */
    protected final boolean carriesOwnItems() {
        if (CharacterInventory.isReal(player)) {
            return true;
        }
        player.sendMessage(MenuStyle.message(player, "menu.not_own_items").color(MenuStyle.BAD_COLOR));
        return false;
    }

    /**
     * Gives the player what they bought or could not sell. If they left meanwhile or a match lent them another
     * inventory, it waits in their collection, as it would be gone with that inventory.
     */
    protected final void handOut(ItemStack goods) {
        if (player.isConnected() && CharacterInventory.isReal(player)) {
            MenuStyle.give(player, goods);
            CharacterInventory.save(player);
            return;
        }
        HItemStack stack = Hephaestus.getStack(goods);
        if (stack == null || plugin.getAuctionHouseManager() == null) {
            plugin.getLogger().severe("There is no collection for " + goods.getAmount() + "x " + goods.getType().getKey() + " of " + player.getName()
                    + " (" + player.getUniqueId() + "), item data " + AuctionHouseManager.encode(goods));
            return;
        }
        plugin.getAuctionHouseManager().keep(player.getUniqueId(), stack);
        player.sendMessage(MenuStyle.message(player, "menu.kept").color(MenuStyle.BAD_COLOR));
    }

    private void failed(Throwable error) {
        plugin.getLogger().log(Level.WARNING, "Menu " + route + " of " + player.getName() + " failed", error);
        player.sendMessage(MenuStyle.message(player, "menu.failed").color(MenuStyle.BAD_COLOR));
    }

    private void sync(Runnable task) {
        // Nobody looks at menus while the server stops
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /* Listeners: public, or the server does not find them in a base class */

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (inventory == null || event.getInventory().getHolder(false) != this) {
            return;
        }
        boolean own = event.getClickedInventory() != inventory;
        // A double click would also collect from the window
        if (own && inventoryUsable() && !event.isShiftClick() && event.getClick() != ClickType.DOUBLE_CLICK) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() == null || own && !inventoryUsable() || !event.getClick().isMouseClick() || event.getClick() == ClickType.DOUBLE_CLICK) {
            return;
        }
        int slot = event.getSlot();
        ClickType type = event.getClick();
        Inventory clicked = inventory;
        // Windows must not change while the click is being handled
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!busy && isOpen() && inventory == clicked) {
                if (own) {
                    shiftOwn(slot);
                } else {
                    handle(slot, type);
                }
            }
        });
    }

    private void handle(int slot, ClickType type) {
        int index = page * PER_PAGE + slot - LIST_START;
        if (slot == BACK_SLOT) {
            goBack();
        } else if (slot == PREVIOUS_SLOT && page > 0) {
            page--;
            draw();
        } else if (slot == NEXT_SLOT && hasNextPage()) {
            page++;
            draw();
        } else if (slot >= LIST_START && slot < LIST_START + PER_PAGE && !entries.isEmpty()) {
            if (index < entries.size()) {
                entries.get(index).action().accept(type);
            }
        } else {
            click(slot, type);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) == this
                && (!inventoryUsable() || event.getRawSlots().stream().anyMatch(slot -> slot < SIZE))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        // A new window of the same menu closes the old one, but is already set by then
        if (event.getInventory().equals(inventory)) {
            HandlerList.unregisterAll(this);
            listening = false;
            closed();
        }
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
