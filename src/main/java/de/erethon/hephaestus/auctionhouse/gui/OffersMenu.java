package de.erethon.hephaestus.auctionhouse.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionGoods;
import de.erethon.hephaestus.auctionhouse.BuyOrder;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * The orders for goods that are all the same: what others sell in the upper two rows, what others want in the lower two.
 */
final class OffersMenu extends PaintedMenu {

    private static final int ITEM_SLOT = 4;
    private static final int WANTED_START = 27;
    private static final int SHOWN = 18;
    private static final int ORDER_SLOT = 47;
    private static final int SELL_SLOT = 51;

    private final HItem item;
    private List<SellOrder> selling = List.of();
    private List<BuyOrder> wanted = List.of();

    OffersMenu(Hephaestus plugin, Player player, HItem item) {
        super(plugin, player, "auction-offers");
        this.item = item;
    }

    @Override
    public void open() {
        String id = item.getKey().toString();
        show("offers", text("offers.title"), -1);
        load(plugin.getAuctionHouseManager().getListings(id), orders -> {
            selling = orders;
            draw();
        });
        load(plugin.getAuctionHouseManager().getBuyOrders(id, ""), orders -> {
            wanted = orders;
            draw();
        });
    }

    @Override
    protected void decorate(Inventory inventory) {
        inventory.setItem(ITEM_SLOT, MenuStyle.described(item.createStack().getBukkitStack(), List.of(
                text("offers.selling", Component.text(selling.size())), text("offers.wanted", Component.text(wanted.size())))));
        for (int i = 0; i < Math.min(SHOWN, selling.size()); i++) {
            SellOrder order = selling.get(i);
            boolean own = order.sellerUuid().equals(player.getUniqueId());
            ItemStack icon = AuctionMenu.visible(AuctionMenu.item(order.itemData()), order.itemId());
            inventory.setItem(LIST_START + i, MenuStyle.described(icon, List.of(
                    text("price", Component.text(order.pricePerUnit())), text("quantity", Component.text(order.quantity())),
                    own ? text("offers.own") : text("offers.buy").color(MenuStyle.GOOD_COLOR))));
        }
        for (int i = 0; i < Math.min(SHOWN, wanted.size()); i++) {
            BuyOrder order = wanted.get(i);
            boolean own = order.buyerUuid().equals(player.getUniqueId());
            inventory.setItem(WANTED_START + i, MenuStyle.icon("menu/coin", text("offers.wants", Component.text(order.quantity())), List.of(
                    text("price", Component.text(order.pricePerUnit())),
                    own ? text("offers.own") : text("offers.sell").color(MenuStyle.GOOD_COLOR))));
        }
        inventory.setItem(ORDER_SLOT, MenuStyle.icon("menu/orders", text("offers.order"), List.of(text("offers.order_hint"))));
        inventory.setItem(SELL_SLOT, MenuStyle.icon("menu/sell", text("offers.sell_own"), List.of(text("offers.sell_hint"))));
    }

    @Override
    protected void click(int slot, ClickType type) {
        int sale = slot - LIST_START;
        int wish = slot - WANTED_START;
        if (slot == ORDER_SLOT) {
            leadTo(() -> TradeMenu.order(plugin, player, item).open());
        } else if (slot == SELL_SLOT) {
            sell(1);
        } else if (sale >= 0 && sale < Math.min(SHOWN, selling.size())) {
            SellOrder order = selling.get(sale);
            if (!order.sellerUuid().equals(player.getUniqueId())) {
                leadTo(() -> TradeMenu.buy(plugin, player, order).open());
            }
        } else if (wish >= 0 && wish < Math.min(SHOWN, wanted.size())) {
            BuyOrder order = wanted.get(wish);
            if (!order.buyerUuid().equals(player.getUniqueId())) {
                sell(order.pricePerUnit());
            }
        }
    }

    /** Offers the first matching stack the player carries. */
    private void sell(int price) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            HItemStack stack = AuctionMenu.sellable(plugin, contents[i]);
            // A level or a name makes it a single piece, which buyers would not find here
            if (stack != null && stack.getItem() == item && !AuctionGoods.isIndividual(stack)) {
                int slot = i;
                leadTo(() -> TradeMenu.sell(plugin, player, slot).at(price).open());
                return;
            }
        }
        player.sendMessage(text("offers.none_carried").color(MenuStyle.BAD_COLOR));
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "auction." + key, arguments);
    }
}
