package de.erethon.hephaestus.auctionhouse.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionGoods;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.BuyOrder;
import de.erethon.hephaestus.auctionhouse.CollectableItem;
import de.erethon.hephaestus.auctionhouse.GearFilter;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.utils.CharacterInventory;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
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
    /** Between gear and goods that are all the same. */
    private static final int SORT_OF_GOODS_SLOT = 7;
    private static final int KIND_SLOT = 46;
    private static final int LEVEL_SLOT = 47;
    private static final int RARITY_SLOT = 48;
    private static final int PRICE_SLOT = 50;
    private static final int ORDER_SLOT = 51;
    static final int LEVEL_STEP = 5;
    static final int HIGHEST_LEVEL = 20;
    static final List<Integer> PRICES = List.of(AuctionHouseManager.MAX_PRICE, 50, 100, 250, 500, 1_000, 5_000, 10_000);

    private final AuctionHouseManager auctionHouse;
    /** Goods and money are only handed out at a trading post. */
    private final boolean atTradingPost;
    private Tab tab = Tab.BROWSE;
    private List<HItem> listed = List.of();
    private List<String> categories = List.of();
    private String category;
    private boolean showGear = true;
    private GearFilter filter = GearFilter.ALL;
    private List<SellOrder> gear = List.of();
    private boolean showBuyOrders;
    private List<SellOrder> sellOrders = List.of();
    private List<BuyOrder> buyOrders = List.of();
    private List<CollectableItem> goods = List.of();
    private long money;
    /** For windows that only borrow the actions of this one. */
    private Runnable afterTrade;

    public AuctionMenu(Hephaestus plugin, Player player, boolean atTradingPost) {
        super(plugin, player, "auction");
        this.auctionHouse = plugin.getAuctionHouseManager();
        this.atTradingPost = atTradingPost;
    }

    @Override
    public void open() {
        fill();
        show(tab == Tab.BROWSE && showGear ? "gear" : "market", text("tab." + tab.id()), tab.slot);
        reload();
    }

    private void reload() {
        switch (tab) {
            case BROWSE -> {
                if (showGear) {
                    GearFilter wanted = filter;
                    load(auctionHouse.getGear(wanted), orders -> {
                        // The answers to quick clicks can arrive in any order
                        if (showGear && wanted.equals(filter)) {
                            gear = orders;
                            update();
                        }
                    });
                    return;
                }
                load(auctionHouse.getDistinctListedItemIds(), ids -> {
                    listed = ids.stream().map(id -> plugin.getLibrary().get(id)).filter(item -> item != null).toList();
                    TreeSet<String> tags = new TreeSet<>();
                    listed.forEach(item -> tags.addAll(item.getTags()));
                    categories = List.copyOf(tags);
                    update();
                });
            }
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
                if (showGear) {
                    gear.forEach(order -> entries.add(new Entry(offer(order), type -> {
                        if (!order.sellerUuid().equals(player.getUniqueId())) {
                            leadTo(() -> TradeMenu.buy(plugin, player, order).open());
                        }
                    })));
                    list(entries);
                    return;
                }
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
                            type -> cancel(order))));
                } else {
                    sellOrders.forEach(order -> entries.add(new Entry(
                            order(item(order.itemData()), order.itemId(), order.quantity(), order.pricePerUnit()),
                            type -> cancel(order))));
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

    private ItemStack offer(SellOrder order) {
        List<Component> lines = new ArrayList<>(List.of(text("price", Component.text(order.pricePerUnit()))));
        if (order.quantity() > 1) {
            lines.add(text("quantity", Component.text(order.quantity())));
        }
        lines.add(order.sellerUuid().equals(player.getUniqueId()) ? text("offers.own") : text("offers.buy").color(MenuStyle.GOOD_COLOR));
        return MenuStyle.described(visible(item(order.itemData()), order.itemId()), lines);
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
                inventory.setItem(SORT_OF_GOODS_SLOT, MenuStyle.icon("menu/swap", text(showGear ? "gear.title" : "gear.goods"),
                        List.of(text(showGear ? "gear.hint" : "gear.goods_hint"), text("orders.swap"))));
                if (showGear) {
                    List<Component> steps = List.of(text("gear.next"), text("gear.previous"));
                    inventory.setItem(KIND_SLOT, MenuStyle.icon("menu/filter", kind(player, filter), steps));
                    inventory.setItem(LEVEL_SLOT, MenuStyle.icon("menu/step", levels(player, filter), steps));
                    inventory.setItem(RARITY_SLOT, MenuStyle.icon("menu/filter", rarity(player, filter), steps));
                    inventory.setItem(PRICE_SLOT, MenuStyle.icon("menu/coin", price(player, filter), steps));
                    inventory.setItem(ORDER_SLOT, MenuStyle.icon("menu/orders", sort(player, filter), steps));
                    info(inventory, gear.isEmpty() ? "gear.empty" : "gear.info");
                    return;
                }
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
        if (tab == Tab.BROWSE && slot == SORT_OF_GOODS_SLOT) {
            showGear = !showGear;
            firstPage();
            leadTo(this::open);
            return;
        }
        if (tab == Tab.BROWSE && showGear) {
            GearFilter changed = changed(slot, type.isRightClick() ? -1 : 1);
            if (changed != filter) {
                filter = changed;
                firstPage();
                update();
                reload();
            }
            return;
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
                    collectMoney(money);
                }
            }
        }
    }

    /* Filters, also for the plain forms */

    private GearFilter changed(int slot, int step) {
        return switch (slot) {
            case KIND_SLOT -> nextKind(filter, step);
            case LEVEL_SLOT -> nextLevels(filter, step);
            case RARITY_SLOT -> nextRarity(filter, step);
            case PRICE_SLOT -> nextPrice(filter, step);
            case ORDER_SLOT -> nextSort(filter, step);
            default -> filter;
        };
    }

    static GearFilter nextKind(GearFilter filter, int step) {
        return filter.withKind(next(Arrays.asList(AuctionGoods.Kind.values()), filter.kind(), step));
    }

    static GearFilter nextRarity(GearFilter filter, int step) {
        return filter.withRarity(next(Arrays.asList(HRarity.values()), filter.rarity(), step));
    }

    /** All levels, then steps of five, then everything above. */
    static GearFilter nextLevels(GearFilter filter, int step) {
        int steps = HIGHEST_LEVEL / LEVEL_STEP;
        int current = filter.equals(filter.withLevels(0, Integer.MAX_VALUE)) ? 0 : (filter.minLevel() - 1) / LEVEL_STEP + 1;
        int next = Math.floorMod(current + step, steps + 2);
        int first = (next - 1) * LEVEL_STEP + 1;
        return next == 0 ? filter.withLevels(0, Integer.MAX_VALUE)
                : filter.withLevels(first, next > steps ? Integer.MAX_VALUE : first + LEVEL_STEP - 1);
    }

    static GearFilter nextPrice(GearFilter filter, int step) {
        return filter.withMaxPrice(PRICES.get(Math.floorMod(PRICES.indexOf(filter.maxPrice()) + step, PRICES.size())));
    }

    static GearFilter nextSort(GearFilter filter, int step) {
        GearFilter.Sort[] sorts = GearFilter.Sort.values();
        return filter.withSort(sorts[Math.floorMod(filter.sort().ordinal() + step, sorts.length)]);
    }

    /** The next one, with null for "all" in front of the first. */
    private static <T> T next(List<T> values, T current, int step) {
        int index = Math.floorMod(values.indexOf(current) + 1 + step, values.size() + 1);
        return index == 0 ? null : values.get(index - 1);
    }

    static Component kind(Player player, GearFilter filter) {
        return MenuStyle.message(player, "auction.gear.kind." + (filter.kind() == null ? "all" : filter.kind().key()));
    }

    static Component levels(Player player, GearFilter filter) {
        if (filter.minLevel() == 0) {
            return MenuStyle.message(player, "auction.gear.level.all");
        }
        return filter.maxLevel() == Integer.MAX_VALUE ? MenuStyle.message(player, "auction.gear.level.from", Component.text(filter.minLevel()))
                : MenuStyle.message(player, "auction.gear.level.range", Component.text(filter.minLevel()), Component.text(filter.maxLevel()));
    }

    static Component rarity(Player player, GearFilter filter) {
        HRarity rarity = filter.rarity();
        return rarity == null ? MenuStyle.message(player, "auction.gear.rarity")
                : MenuStyle.message(player, "rarity." + rarity.name().toLowerCase(Locale.ROOT) + ".name").color(rarity.getTooltipColor());
    }

    static Component price(Player player, GearFilter filter) {
        return filter.maxPrice() == AuctionHouseManager.MAX_PRICE ? MenuStyle.message(player, "auction.gear.price.all")
                : MenuStyle.message(player, "auction.gear.price.up_to", Component.text(filter.maxPrice()));
    }

    static Component sort(Player player, GearFilter filter) {
        return MenuStyle.message(player, "auction.gear.sort." + filter.sort().name().toLowerCase(Locale.ROOT));
    }

    /* Trades */

    AuctionMenu after(Runnable afterTrade) {
        this.afterTrade = afterTrade;
        return this;
    }

    void cancel(SellOrder order) {
        trade(() -> "cancels sell order " + order.id() + " of " + order.quantity() + "x " + order.itemId(),
                auctionHouse.cancelSellOrder(player.getUniqueId(), order.id()), this::cancelled);
    }

    void cancel(BuyOrder order) {
        trade(() -> "cancels buy order " + order.id() + " of " + order.quantity() + "x " + order.itemId(),
                auctionHouse.cancelBuyOrder(player.getUniqueId(), order.id()), this::cancelled);
    }

    void collectMoney(long about) {
        trade(() -> "collects the money from the auction house, about " + about + " herone", auctionHouse.collectMoney(player.getUniqueId()), amount -> {
            if (amount != null && amount > 0) {
                tell("collection.paid", true, Component.text(amount));
            }
            refresh();
        });
    }

    private void cancelled(Boolean success) {
        if (success != null) {
            tell(success ? "orders.cancelled" : "orders.gone", success);
        }
        refresh();
    }

    void collect(CollectableItem item) {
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
        } else if (afterTrade != null && player.isConnected()) {
            afterTrade.run();
        }
    }

    private void tell(String key, boolean good, Component... arguments) {
        player.sendMessage(text(key, arguments).color(good ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "auction." + key, arguments);
    }
}
