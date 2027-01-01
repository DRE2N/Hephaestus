package de.erethon.hephaestus.auctionhouse.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager.OrderResult;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.utils.CharacterInventory;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * How many for how much: the last step before buying, ordering or selling. The title shows the sum.
 */
final class TradeMenu extends PaintedMenu {

    private enum Kind {
        BUY, ORDER, SELL
    }

    private static final int ITEM_SLOT = 13;
    private static final int LESS_SLOT = 28;
    private static final int QUANTITY_SLOT = 29;
    private static final int MORE_SLOT = 30;
    private static final int CHEAPER_SLOT = 32;
    private static final int PRICE_SLOT = 33;
    private static final int DEARER_SLOT = 34;
    private static final int CONFIRM_SLOT = 49;

    private final Kind kind;
    private final ItemStack item;
    private final int limit;
    private int quantity = 1;
    private int price = 1;
    /** Only for {@link Kind#BUY}. */
    private long orderId;
    private String itemId;
    /** Where the item lies in the player's inventory, only for {@link Kind#SELL}. */
    private int inventorySlot;

    private TradeMenu(Hephaestus plugin, Player player, Kind kind, ItemStack item, int limit) {
        super(plugin, player, "auction-trade");
        this.kind = kind;
        this.item = item;
        this.limit = limit;
    }

    static TradeMenu buy(Hephaestus plugin, Player player, SellOrder order) {
        TradeMenu menu = new TradeMenu(plugin, player, Kind.BUY,
                AuctionMenu.visible(AuctionMenu.item(order.itemData()), order.itemId()), order.quantity());
        menu.orderId = order.id();
        menu.itemId = order.itemId();
        menu.price = order.pricePerUnit();
        return menu;
    }

    static TradeMenu order(Hephaestus plugin, Player player, HItem item) {
        TradeMenu menu = new TradeMenu(plugin, player, Kind.ORDER, item.createStack().getBukkitStack(), AuctionHouseManager.MAX_QUANTITY);
        menu.itemId = item.getKey().toString();
        return menu;
    }

    static TradeMenu sell(Hephaestus plugin, Player player, int inventorySlot) {
        ItemStack stack = player.getInventory().getItem(inventorySlot);
        TradeMenu menu = new TradeMenu(plugin, player, Kind.SELL, stack.asOne(), stack.getAmount());
        menu.itemId = Hephaestus.getItem(stack).getKey().toString();
        menu.inventorySlot = inventorySlot;
        menu.quantity = stack.getAmount();
        return menu;
    }

    TradeMenu at(int price) {
        this.price = price;
        return this;
    }

    TradeMenu amount(int quantity) {
        this.quantity = Math.clamp(quantity, 1, limit);
        return this;
    }

    @Override
    public void open() {
        show("trade", text("sum", Component.text(quantity), Component.text(price), Component.text((long) quantity * price)), -1);
    }

    @Override
    protected void decorate(Inventory inventory) {
        inventory.setItem(ITEM_SLOT, item);
        List<Component> steps = List.of(text("step"), text("step_shift"));
        inventory.setItem(LESS_SLOT, MenuStyle.icon("crafting/minus", text("less"), steps));
        inventory.setItem(QUANTITY_SLOT, MenuStyle.icon("crafting/quantity", text("quantity", Component.text(quantity)),
                kind == Kind.ORDER ? List.of() : List.of(text("available", Component.text(limit)))));
        inventory.setItem(MORE_SLOT, MenuStyle.icon("crafting/plus", text("more"), steps));
        inventory.setItem(PRICE_SLOT, MenuStyle.icon("menu/coin", text("price", Component.text(price)), List.of()));
        if (kind != Kind.BUY) {
            List<Component> priceSteps = List.of(text("step"), text("step_shift"), text("step_right"));
            inventory.setItem(CHEAPER_SLOT, MenuStyle.icon("crafting/minus", text("cheaper"), priceSteps));
            inventory.setItem(DEARER_SLOT, MenuStyle.icon("crafting/plus", text("dearer"), priceSteps));
        }
        String name = kind.name().toLowerCase(Locale.ROOT);
        inventory.setItem(CONFIRM_SLOT, MenuStyle.icon("menu/confirm", text("confirm." + name), List.of(
                text("total", Component.text((long) quantity * price)), text("confirm." + name + "_hint"))));
    }

    @Override
    protected void click(int slot, ClickType type) {
        int step = (type.isShiftClick() ? 10 : 1) * (type.isRightClick() ? 100 : 1);
        int quantityStep = type.isShiftClick() ? 10 : 1;
        switch (slot) {
            case LESS_SLOT -> change(quantity - quantityStep, price);
            case MORE_SLOT -> change(quantity + quantityStep, price);
            case CHEAPER_SLOT -> change(quantity, price - step);
            case DEARER_SLOT -> change(quantity, price + step);
            case CONFIRM_SLOT -> confirm();
            default -> {
            }
        }
    }

    private void change(int newQuantity, int newPrice) {
        quantity = Math.clamp(newQuantity, 1, limit);
        if (kind != Kind.BUY) {
            price = Math.clamp(newPrice, 1, AuctionHouseManager.MAX_PRICE);
        }
        leadTo(this::open);
    }

    /** Also works without the window. */
    void confirm() {
        AuctionHouseManager auctionHouse = plugin.getAuctionHouseManager();
        switch (kind) {
            case BUY -> finish(auctionHouse.buy(player.getUniqueId(), orderId, quantity), null);
            case ORDER -> finish(auctionHouse.createBuyOrder(player.getUniqueId(), itemId, quantity, price), null);
            case SELL -> {
                if (!carriesOwnItems()) {
                    return;
                }
                ItemStack carried = player.getInventory().getItem(inventorySlot);
                if (carried == null || !carried.isSimilar(item) || carried.getAmount() < quantity) {
                    player.sendMessage(text("moved").color(MenuStyle.BAD_COLOR));
                    goBack();
                    return;
                }
                ItemStack goods = carried.asQuantity(quantity);
                HItemStack stack = AuctionMenu.sellable(plugin, goods);
                if (stack == null) {
                    return;
                }
                CompletableFuture<OrderResult> sale = auctionHouse.createSellOrder(player.getUniqueId(), stack, price);
                player.getInventory().setItem(inventorySlot, carried.getAmount() == quantity ? null : carried.asQuantity(carried.getAmount() - quantity));
                // Not only once it is listed: after a crash in between, the item would be in both places
                CharacterInventory.save(player);
                finish(sale, goods);
            }
        }
    }

    /** @param goods what the player gets back if nothing came of it, or null */
    private void finish(CompletableFuture<OrderResult> future, ItemStack goods) {
        trade(() -> kind + " " + quantity + "x " + itemId + " for " + price + " herone each"
                + (kind == Kind.BUY ? ", sell order " + orderId : "")
                + (goods == null ? "" : ", item data " + AuctionHouseManager.encode(goods)), future, result -> {
            boolean success = result != null && result.success();
            if (!success && goods != null && (result == null || result.outcome() != AuctionHouseManager.Outcome.UNKNOWN)) {
                handOut(goods);
            }
            if (result != null) {
                player.sendMessage(text("result." + result.outcome().name().toLowerCase(Locale.ROOT))
                        .color(success ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
            }
            if (isOpen() && (success || goods != null || result != null && result.outcome() == AuctionHouseManager.Outcome.GONE)) {
                goBack();
            }
        });
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "auction." + key, arguments);
    }
}
