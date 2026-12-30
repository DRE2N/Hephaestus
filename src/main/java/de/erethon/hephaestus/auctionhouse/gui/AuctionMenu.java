package de.erethon.hephaestus.auctionhouse.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.BuyOrder;
import de.erethon.hephaestus.auctionhouse.CollectableItem;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.utils.CharacterInventory;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.logging.Level;

/**
 * The auction house: tabs in the top row, what they hold below.
 */
public final class AuctionMenu extends PaintedMenu {

    private enum Tab {
        BROWSE(2), SELL(3), ORDERS(4), COLLECTION(5);

        private final int slot;

        Tab(int slot) {
            this.slot = slot;
        }

        private String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Category, kind of orders or money, depending on the tab. */
    private static final int OPTION_SLOT = 8;

    private final AuctionHouseManager auctionHouse;
    /** Goods and money are only handed out at a trading post. */
    private final boolean atTradingPost;
    private Tab tab = Tab.BROWSE;
    private List<HItem> listed = List.of();
    private List<String> categories = List.of();
    private String category;
    private boolean showBuyOrders;
    private List<SellOrder> sellOrders = List.of();
    private List<BuyOrder> buyOrders = List.of();
    private List<CollectableItem> goods = List.of();
    private long money;

    public AuctionMenu(Hephaestus plugin, Player player, boolean atTradingPost) {
        super(plugin, player, "auction");
        this.auctionHouse = plugin.getAuctionHouseManager();
        this.atTradingPost = atTradingPost;
    }

    @Override
    public void open() {
        fill();
        show("market", text("tab." + tab.id()), tab.slot);
        reload();
    }

    private void reload() {
        switch (tab) {
            case BROWSE -> load(auctionHouse.getDistinctListedItemIds(), ids -> {
                listed = ids.stream().map(id -> plugin.getLibrary().get(id)).filter(item -> item != null).toList();
                TreeSet<String> tags = new TreeSet<>();
                listed.forEach(item -> tags.addAll(item.getTags()));
                categories = List.copyOf(tags);
                update();
            });
            case SELL -> {
            }
            case ORDERS -> {
                load(auctionHouse.getPlayerSellOrders(player.getUniqueId()), orders -> {
                    sellOrders = orders;
                    update();
                });
                load(auctionHouse.getPlayerBuyOrders(player.getUniqueId()), orders -> {
                    buyOrders = orders;
                    update();
                });
            }
            case COLLECTION -> {
                load(auctionHouse.getCollectableItems(player.getUniqueId()), items -> {
                    goods = items;
                    update();
                });
                load(auctionHouse.getCollectableMoney(player.getUniqueId()), amount -> {
                    money = amount;
                    update();
                });
            }
        }
    }

    private void update() {
        fill();
        draw();
    }

    private void fill() {
        List<Entry> entries = new ArrayList<>();
        switch (tab) {
            case BROWSE -> {
                for (HItem item : listed) {
                    if (category == null || item.getTags().contains(category)) {
                        entries.add(new Entry(MenuStyle.described(item.createStack().getBukkitStack(), List.of(text("browse.click").color(MenuStyle.GOOD_COLOR))),
                                type -> leadTo(() -> new OffersMenu(plugin, player, item).open())));
                    }
                }
            }
            case SELL -> {
                ItemStack[] contents = player.getInventory().getStorageContents();
                for (int i = 0; i < contents.length; i++) {
                    int slot = i;
                    if (contents[i] != null && !contents[i].isEmpty() && plugin.getLibrary().getItem(contents[i]) != null) {
                        entries.add(new Entry(MenuStyle.described(contents[i], List.of(text("sell.click").color(MenuStyle.GOOD_COLOR))),
                                type -> leadTo(() -> TradeMenu.sell(plugin, player, slot).open())));
                    }
                }
            }
            case ORDERS -> {
                if (showBuyOrders) {
                    buyOrders.forEach(order -> entries.add(new Entry(
                            order(HItemUtil.createItemStack(order.itemId(), 1), order.itemId(), order.quantity(), order.pricePerUnit()),
                            type -> trade(() -> "cancels buy order " + order.id() + " of " + order.quantity() + "x " + order.itemId(),
                                    auctionHouse.cancelBuyOrder(player.getUniqueId(), order.id()), this::cancelled))));
                } else {
                    sellOrders.forEach(order -> entries.add(new Entry(
                            order(item(order.itemData()), order.itemId(), order.quantity(), order.pricePerUnit()),
                            type -> trade(() -> "cancels sell order " + order.id() + " of " + order.quantity() + "x " + order.itemId(),
                                    auctionHouse.cancelSellOrder(player.getUniqueId(), order.id()), this::cancelled))));
                }
            }
            case COLLECTION -> goods.forEach(item -> entries.add(new Entry(
                    MenuStyle.described(visible(item(item.itemData()), item.itemId()), List.of(
                            text("quantity", Component.text(item.quantity())),
                            atTradingPost ? text("collection.click").color(MenuStyle.GOOD_COLOR) : text("collection.elsewhere").color(MenuStyle.BAD_COLOR))),
                    type -> collect(item))));
        }
        list(entries);
    }

    private ItemStack order(ItemStack item, String itemId, int quantity, int price) {
        return MenuStyle.described(visible(item, itemId), List.of(
                text("quantity", Component.text(quantity)),
                text("price", Component.text(price)),
                text("total", Component.text((long) quantity * price)),
                text("orders.cancel").color(MenuStyle.BAD_COLOR)));
    }

    /** The item as the auction house knows it, or null if it cannot be sold. */
    static HItemStack sellable(Hephaestus plugin, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        HItemStack stack = plugin.getLibrary().get(item);
        return stack == null || stack.getItem() == null ? null : stack;
    }

    /** One of the stored items, or null if it can no longer be read. */
    static ItemStack item(byte[] data) {
        try {
            return ItemStack.deserializeBytes(data).asOne();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static ItemStack visible(ItemStack item, String itemId) {
        if (item != null && !item.getType().isAir()) {
            return item;
        }
        return MenuStyle.icon("crafting/unknown", Component.text(itemId), List.of());
    }

    @Override
    protected void decorate(Inventory inventory) {
        for (Tab other : Tab.values()) {
            inventory.setItem(other.slot, MenuStyle.icon("menu/" + other.id(), text("tab." + other.id()), List.of(text("tab." + other.id() + "_hint"))));
        }
        switch (tab) {
            case BROWSE -> {
                if (!categories.isEmpty()) {
                    inventory.setItem(OPTION_SLOT, MenuStyle.icon("menu/filter",
                            category == null ? text("browse.all") : text("browse.category", Component.text(category)), List.of(text("browse.filter"))));
                }
                info(inventory, listed.isEmpty() ? "browse.empty" : "browse.info");
            }
            case SELL -> info(inventory, "sell.info");
            case ORDERS -> {
                inventory.setItem(OPTION_SLOT, MenuStyle.icon("menu/swap", text(showBuyOrders ? "orders.buying" : "orders.selling"),
                        List.of(text("orders.count", Component.text(sellOrders.size()), Component.text(buyOrders.size())), text("orders.swap"))));
                info(inventory, "orders.info");
            }
            case COLLECTION -> {
                inventory.setItem(OPTION_SLOT, MenuStyle.icon("menu/coin", text("collection.money", Component.text(money)),
                        List.of(!atTradingPost ? text("collection.elsewhere").color(MenuStyle.BAD_COLOR)
                                : text(money > 0 ? "collection.money_click" : "collection.no_money"))));
                info(inventory, goods.isEmpty() ? "collection.empty" : "collection.info");
            }
        }
    }

    private void info(Inventory inventory, String key) {
        inventory.setItem(INFO_SLOT, MenuStyle.icon("crafting/unknown", text("tab." + tab.id()), List.of(text(key))));
    }

    @Override
    protected void click(int slot, ClickType type) {
        for (Tab other : Tab.values()) {
            if (slot == other.slot && other != tab) {
                tab = other;
                firstPage();
                leadTo(this::open);
                return;
            }
        }
        if (slot != OPTION_SLOT) {
            return;
        }
        switch (tab) {
            case BROWSE -> {
                int next = categories.indexOf(category) + 1;
                category = next < categories.size() ? categories.get(next) : null;
                firstPage();
                update();
            }
            case SELL -> {
            }
            case ORDERS -> {
                showBuyOrders = !showBuyOrders;
                firstPage();
                update();
            }
            case COLLECTION -> {
                if (atTradingPost && money > 0) {
                    trade(() -> "collects the money from the auction house, about " + money + " herone", auctionHouse.collectMoney(player.getUniqueId()), amount -> {
                        if (amount != null && amount > 0) {
                            tell("collection.paid", true, Component.text(amount));
                        }
                        refresh();
                    });
                }
            }
        }
    }

    private void cancelled(Boolean success) {
        if (success != null) {
            tell(success ? "orders.cancelled" : "orders.gone", success);
        }
        refresh();
    }

    private void collect(CollectableItem item) {
        ItemStack stack = item(item.itemData());
        if (!atTradingPost || stack == null) {
            tell(atTradingPost ? "collection.broken" : "collection.elsewhere", false);
            return;
        }
        if (!carriesOwnItems()) {
            return;
        }
        if (player.getInventory().firstEmpty() == -1) {
            tell("inventory_full", false);
            return;
        }
        String goods = item.quantity() + "x " + item.itemId() + ", id " + item.id() + " in ah_collectable_items";
        trade(() -> "collects " + goods, auctionHouse.takeItem(player.getUniqueId(), item.id()), taken -> {
            if (Boolean.TRUE.equals(taken)) {
                // A match can have started meanwhile, and the item would be gone with the inventory it lends
                if (!player.isConnected() || !carriesOwnItems()) {
                    putBack(item.id(), goods);
                    return;
                }
                stack.setAmount(item.quantity());
                MenuStyle.give(player, stack);
                CharacterInventory.save(player);
            }
            refresh();
        });
    }

    /** Back into the collection, where it is marked as handed out. */
    private void putBack(long id, String goods) {
        String what = player.getName() + " (" + player.getUniqueId() + ") could not get this, back into the collection: " + goods;
        plugin.getPendingTrades().add(() -> what, auctionHouse.returnItem(player.getUniqueId(), id), (returned, error) -> {
            if (!Boolean.TRUE.equals(returned)) {
                plugin.getLogger().log(Level.SEVERE, "This failed, so the item may be missing. " + what, error);
            }
            refresh();
        });
    }

    private void refresh() {
        if (isOpen()) {
            reload();
        }
    }

    private void tell(String key, boolean good, Component... arguments) {
        player.sendMessage(text(key, arguments).color(good ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "auction." + key, arguments);
    }
}
