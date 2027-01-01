package de.erethon.hephaestus.shops.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.shops.Shop;
import de.erethon.hephaestus.shops.Shop.TransactionType;
import de.erethon.hephaestus.utils.CharacterInventory;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.TychePlugin;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The goods of a shop: left click buys, right click sells, shift does so by the stack.
 */
public final class ShopMenu extends PaintedMenu {

    private static final String CURRENCY = "herone";
    private static final int STACK = 64;
    /** Players with an unfinished purchase, so closing and reopening the shop cannot spend the same stock twice. */
    private static final Set<UUID> TRADING = new HashSet<>();

    private final Shop shop;
    private final Map<String, Integer> stock = new HashMap<>();
    private long balance;

    public ShopMenu(Hephaestus plugin, Player player, Shop shop) {
        super(plugin, player, "shop:" + shop.getId());
        this.shop = shop;
    }

    @Override
    public void open() {
        fill();
        show("shop", Component.text(shop.getDisplayName()), -1);
        reload();
    }

    private void reload() {
        Map<String, CompletableFuture<Integer>> loading = new HashMap<>();
        for (Shop.ShopItem item : shop.getItems()) {
            loading.put(item.getItemId(), plugin.getShopManager().getPlayerStock(player.getUniqueId(), shop.getId(), item.getItemId(), item));
        }
        CompletableFuture<Long> money = economy() == null ? CompletableFuture.completedFuture(0L)
                : economy().getBalance(player.getUniqueId(), OwnerType.PLAYER, CURRENCY);
        List<CompletableFuture<?>> all = new ArrayList<>(loading.values());
        all.add(money);
        load(CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)), done -> {
            loading.forEach((id, future) -> stock.put(id, future.join()));
            balance = money.join();
            fill();
            draw();
        });
    }

    private static EconomyService economy() {
        return Bukkit.getPluginManager().isPluginEnabled("Tyche") ? TychePlugin.getEconomyService() : null;
    }

    private static boolean buyable(Shop.ShopItem item) {
        return item.getTransactionType() != TransactionType.SELL;
    }

    private static boolean sellable(Shop.ShopItem item) {
        return item.getTransactionType() != TransactionType.BUY;
    }

    private void fill() {
        List<Entry> entries = new ArrayList<>();
        for (Shop.ShopItem item : shop.getItems()) {
            entries.add(new Entry(MenuStyle.described(goods(item, 1), lines(item)), type -> {
                if (type.isRightClick()) {
                    sell(item, type.isShiftClick());
                } else {
                    buy(item, type.isShiftClick() ? STACK : 1);
                }
            }));
        }
        list(entries);
    }

    private List<Component> lines(Shop.ShopItem item) {
        List<Component> lines = new ArrayList<>();
        if (buyable(item)) {
            lines.add(text("buy_price", Component.text(item.getBuyPrice()))
                    .color(balance >= item.getBuyPrice() ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
            if (!item.hasInfiniteStock()) {
                int left = stock.getOrDefault(item.getItemId(), 0);
                lines.add(text("stock", Component.text(left)).color(left > 0 ? MenuStyle.TEXT_COLOR : MenuStyle.BAD_COLOR));
            }
        }
        if (sellable(item)) {
            lines.add(text("sell_price", Component.text(item.getSellPrice())));
        }
        if (buyable(item)) {
            lines.add(text("click_buy"));
        }
        if (sellable(item)) {
            lines.add(text("click_sell"));
        }
        return lines;
    }

    private static ItemStack goods(Shop.ShopItem item, int amount) {
        ItemStack stack = item.getHItem().createStack().getBukkitStack().clone();
        stack.setAmount(amount);
        return stack;
    }

    @Override
    protected void decorate(Inventory inventory) {
        inventory.setItem(INFO_SLOT, MenuStyle.icon("menu/coin", text("balance", Component.text(balance)), List.of(text("shift"))));
    }

    @Override
    protected void click(int slot, ClickType type) {
    }

    private void buy(Shop.ShopItem item, int amount) {
        UUID id = player.getUniqueId();
        if (!buyable(item)) {
            deny("not_for_sale");
        } else if (!item.hasInfiniteStock() && stock.getOrDefault(item.getItemId(), 0) < amount) {
            deny("sold_out", Component.text(stock.getOrDefault(item.getItemId(), 0)));
        } else if (economy() == null) {
            deny("no_economy");
        } else if (!carriesOwnItems()) {
            return;
        } else if (!fits(goods(item, amount))) {
            deny("inventory_full");
        } else if (TRADING.add(id)) {
            long price = item.getBuyPrice() * amount;
            CompletableFuture<Boolean> paid = price <= 0 ? CompletableFuture.completedFuture(true)
                    : Payments.withdraw(id, price, "Bought " + amount + "x " + item.getItemId() + " from " + shop.getDisplayName(), plugin.getLogger());
            CompletableFuture<Purchase> bought = paid.thenCompose(success -> {
                if (!success) {
                    return CompletableFuture.completedFuture(Purchase.NO_MONEY);
                }
                if (item.hasInfiniteStock()) {
                    return CompletableFuture.completedFuture(Purchase.DONE);
                }
                return takeFromStock(id, item, amount, price);
            });
            trade(() -> "buys " + amount + "x " + item.getItemId() + " for " + price + " herone from the shop " + shop.getId(), bought, result -> {
                TRADING.remove(id);
                if (result != null && result.left() >= 0) {
                    deny("sold_out", Component.text(result.left()));
                } else if (result != null && result.paid()) {
                    handOut(goods(item, amount));
                    tell("bought", Component.text(amount), name(item), Component.text(price));
                } else if (result != null) {
                    deny("no_money", Component.text(price));
                }
                refresh();
            });
        }
    }

    /** How a purchase ended. @param left what the stock still holds if that was too little, otherwise -1 */
    private record Purchase(boolean paid, int left) {

        private static final Purchase DONE = new Purchase(true, -1);
        private static final Purchase NO_MONEY = new Purchase(false, -1);
    }

    /** Takes the paid goods out of the player's stock. If the stock is too low after all, the money goes back. */
    private CompletableFuture<Purchase> takeFromStock(UUID id, Shop.ShopItem item, int amount, long price) {
        CompletableFuture<Integer> left = plugin.getShopManager().decreasePlayerStock(id, shop.getId(), item.getItemId(), amount);
        return left.handle((value, error) -> error).thenCompose(error -> {
            if (error != null) {
                return giveBack(id, price, error);
            }
            int rest = left.join();
            if (rest < 0) {
                return CompletableFuture.completedFuture(Purchase.DONE);
            }
            // The menu showed more than there was, for example one that was opened while another purchase was running
            return refund(id, price).thenApply(done -> new Purchase(false, rest));
        });
    }

    /** Fails with the given error once the money is back. */
    private CompletableFuture<Purchase> giveBack(UUID id, long price, Throwable error) {
        return refund(id, price).thenCompose(done -> CompletableFuture.failedFuture(error));
    }

    private CompletableFuture<?> refund(UUID id, long price) {
        return price <= 0 ? CompletableFuture.completedFuture(null) : pay(id, price, "Refund from " + shop.getDisplayName());
    }

    private CompletableFuture<Boolean> pay(UUID id, long price, String reason) {
        AuctionHouseManager auctionHouse = plugin.getAuctionHouseManager();
        return auctionHouse == null ? Payments.deposit(id, price, reason, plugin.getLogger()) : auctionHouse.pay(id, price, reason);
    }

    private boolean fits(ItemStack goods) {
        int room = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.getType().isAir()) {
                room += goods.getMaxStackSize();
            } else if (stack.isSimilar(goods)) {
                room += Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            }
        }
        return room >= goods.getAmount();
    }

    private void sell(Shop.ShopItem item, boolean all) {
        if (!sellable(item)) {
            deny("not_wanted");
            return;
        }
        if (economy() == null) {
            deny("no_economy");
            return;
        }
        if (!carriesOwnItems()) {
            return;
        }
        ItemStack sample = goods(item, 1);
        int carried = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.isSimilar(sample)) {
                carried += stack.getAmount();
            }
        }
        if (carried == 0) {
            deny("none_carried");
            return;
        }
        int amount = all ? carried : 1;
        int left = amount;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (left > 0 && stack != null && stack.isSimilar(sample)) {
                int taken = Math.min(left, stack.getAmount());
                stack.setAmount(stack.getAmount() - taken);
                left -= taken;
            }
        }
        CharacterInventory.save(player);
        long price = item.getSellPrice() * amount;
        CompletableFuture<Boolean> paid = price <= 0 ? CompletableFuture.completedFuture(true)
                : Payments.deposit(player.getUniqueId(), price, "Sold " + amount + "x " + item.getItemId() + " to " + shop.getDisplayName(), plugin.getLogger());
        trade(() -> "sells " + amount + "x " + item.getItemId() + " for " + price + " herone to the shop " + shop.getId(), paid, success -> {
            if (Boolean.FALSE.equals(success)) {
                handOut(goods(item, amount));
                player.sendMessage(MenuStyle.message(player, "menu.failed").color(MenuStyle.BAD_COLOR));
            } else if (success != null) {
                tell("sold", Component.text(amount), name(item), Component.text(price));
            }
            refresh();
        });
    }

    private static Component name(Shop.ShopItem item) {
        return goods(item, 1).effectiveName();
    }

    private void refresh() {
        if (isOpen()) {
            reload();
        }
    }

    private void deny(String key, Component... arguments) {
        player.sendMessage(text(key, arguments).color(MenuStyle.BAD_COLOR));
    }

    private void tell(String key, Component... arguments) {
        player.sendMessage(text(key, arguments).color(MenuStyle.GOOD_COLOR));
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "shop." + key, arguments);
    }
}
