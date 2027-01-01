package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import org.bukkit.inventory.ItemStack;

import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * The auction house, similar to GW2's Trading Post. Buyers pay up front; goods, earnings and refunds wait in
 * the collection of their owner. Orders match at the price of the one that was there first. Gear has no orders to
 * buy: every piece is listed by itself, see {@link AuctionGoods#isIndividual}.
 */
public class AuctionHouseManager {

    public static final int MAX_PRICE = 1_000_000;
    public static final int MAX_QUANTITY = 9_999;
    /** How many pieces of gear one search shows. */
    private static final int MAX_GEAR = 180;

    private final Hephaestus plugin;
    private final AuctionHouseDatabaseManager databaseManager;

    public AuctionHouseManager(Hephaestus plugin, AuctionHouseDatabaseManager databaseManager) {
        this.plugin = plugin;
        this.databaseManager = databaseManager;
    }

    /** How a trade ended. The menus have a text for each. */
    public enum Outcome {
        BOUGHT("Item purchased successfully"),
        SOLD("Item sold successfully"),
        LISTED("Order created"),
        GONE("These items are no longer available"),
        OWN("This is your own order"),
        FUNDS("Insufficient funds"),
        NO_ECONOMY("Economy service is not available"),
        INVALID("Invalid quantity or price"),
        GEAR("Gear is only sold piece by piece"),
        /** Goods and money must stay where they are, or there could be twice as many. */
        UNKNOWN("The connection was lost during the trade. Please check your orders and your collection");

        private final String message;

        Outcome(String message) {
            this.message = message;
        }
    }

    /** The web market sends this as JSON. */
    public record OrderResult(boolean success, String message, long orderId, Outcome outcome) {

        private static OrderResult of(Outcome outcome, long orderId) {
            boolean success = outcome == Outcome.BOUGHT || outcome == Outcome.SOLD || outcome == Outcome.LISTED;
            return new OrderResult(success, outcome.message, orderId, outcome);
        }
    }

    private static CompletableFuture<OrderResult> done(Outcome outcome) {
        return CompletableFuture.completedFuture(OrderResult.of(outcome, -1));
    }

    /* Trades */

    /** Sells to matching buy orders and lists the rest. The caller has already taken the items from the player. */
    public CompletableFuture<OrderResult> createSellOrder(UUID player, HItemStack stack, int pricePerUnit) {
        int quantity = stack.getVanillaStack().getCount();
        if (quantity < 1 || pricePerUnit < 1 || pricePerUnit > MAX_PRICE) {
            return done(Outcome.INVALID);
        }
        return databaseManager.sell(player, stack.getItem().getKey().toString(), serializeUpgrades(stack),
                        serializeItemStack(stack), quantity, pricePerUnit, AuctionGoods.traits(stack))
                .thenApply(order -> OrderResult.of(order.isPresent() ? Outcome.LISTED : Outcome.SOLD, order.orElse(-1L)))
                .exceptionally(error -> unknown(player, quantity + "x " + stack.getItem().getKey() + ", item data " + encode(stack.getBukkitStack()) + ",", error));
    }

    /** Charges the player, buys from matching sell orders and leaves a buy order for the rest. */
    public CompletableFuture<OrderResult> createBuyOrder(UUID player, String itemId, int quantity, int pricePerUnit) {
        if (quantity < 1 || quantity > MAX_QUANTITY || pricePerUnit < 1 || pricePerUnit > MAX_PRICE) {
            return done(Outcome.INVALID);
        }
        HItem item = plugin.getLibrary().get(itemId);
        if (item != null && AuctionGoods.isGear(item)) {
            return done(Outcome.GEAR);
        }
        return paid(player, (long) quantity * pricePerUnit, itemId, quantity, () -> databaseManager.order(player, itemId, "", quantity, pricePerUnit)
                .thenApply(order -> OrderResult.of(order.isPresent() ? Outcome.LISTED : Outcome.BOUGHT, order.orElse(-1L))));
    }

    /** Charges the player and buys from one sell order. */
    public CompletableFuture<OrderResult> buy(UUID player, long orderId, int quantity) {
        if (quantity < 1) {
            return done(Outcome.INVALID);
        }
        return databaseManager.getSellOrderById(orderId).thenCompose(found -> {
            if (found.isEmpty() || found.get().quantity() < quantity) {
                return done(Outcome.GONE);
            }
            SellOrder order = found.get();
            if (order.sellerUuid().equals(player)) {
                return done(Outcome.OWN);
            }
            // The price of an order never changes, only how much is left
            return paid(player, (long) quantity * order.pricePerUnit(), order.itemId(), quantity,
                    () -> databaseManager.takeFromSellOrder(orderId, player, quantity)
                            .thenApply(taken -> OrderResult.of(taken ? Outcome.BOUGHT : Outcome.GONE, orderId)));
        });
    }

    /** Buys from the cheapest sell order, at most as much as it has. Never gear, as nobody would know which piece they get. */
    public CompletableFuture<OrderResult> instantBuy(UUID player, String itemId, String upgrades, int quantity) {
        return databaseManager.getBestSellOrder(itemId, upgrades).thenCompose(order -> order
                .map(best -> buy(player, best.id(), Math.min(quantity, best.quantity())))
                .orElseGet(() -> done(Outcome.GONE)));
    }

    private CompletableFuture<OrderResult> paid(UUID player, long price, String itemId, int quantity, Supplier<CompletableFuture<OrderResult>> trade) {
        if (!Payments.isAvailable()) {
            return done(Outcome.NO_ECONOMY);
        }
        return Payments.withdraw(player, price, "Auction house: " + itemId, plugin.getLogger()).thenCompose(charged -> {
            if (!charged) {
                return done(Outcome.FUNDS);
            }
            CompletableFuture<OrderResult> outcome = trade.get();
            return outcome.handle((result, error) -> error == null ? result.success() : UnknownOutcomeException.is(error))
                    .thenCompose(spent -> spent ? outcome
                            : pay(player, price, "Auction house refund: " + itemId).thenCompose(paid -> outcome));
        }).exceptionally(error -> unknown(player, price + " herone for " + quantity + "x " + itemId, error));
    }

    /** @throws CompletionException the error, if it is certain that nothing changed */
    private OrderResult unknown(UUID player, String given, Throwable error) {
        if (!UnknownOutcomeException.is(error)) {
            throw error instanceof CompletionException known ? known : new CompletionException(error);
        }
        plugin.getLogger().log(Level.SEVERE, player + " gave " + given + " and may have got nothing for it", error);
        return OrderResult.of(Outcome.UNKNOWN, -1);
    }

    /**
     * Pays a player, or puts the money into their collection if it certainly did not reach their account.
     *
     * @return whether it went to their account. Fails with an {@link UnknownOutcomeException} if they may have it already
     */
    public CompletableFuture<Boolean> pay(UUID player, long amount, String reason) {
        return Payments.deposit(player, amount, reason, plugin.getLogger()).thenCompose(paid -> paid ? CompletableFuture.completedFuture(true)
                : databaseManager.addCollectableMoney(player, amount).whenComplete((stored, error) -> {
                    if (error != null) {
                        plugin.getLogger().log(Level.SEVERE, player + " did not get " + amount + " herone (" + reason + "), and their collection could not take it", error);
                    }
                }).thenApply(stored -> false));
    }

    public CompletableFuture<Boolean> cancelSellOrder(UUID player, long orderId) {
        return databaseManager.cancelSellOrder(player, orderId);
    }

    public CompletableFuture<Boolean> cancelBuyOrder(UUID player, long orderId) {
        return databaseManager.cancelBuyOrder(player, orderId);
    }

    /* Collection */

    public CompletableFuture<List<CollectableItem>> getCollectableItems(UUID player) {
        return databaseManager.getCollectableItems(player);
    }

    public CompletableFuture<Long> getCollectableMoney(UUID player) {
        return databaseManager.getCollectableMoney(player);
    }

    /** Takes an item out of the collection. Only hand it out if this returns true. */
    public CompletableFuture<Boolean> takeItem(UUID player, long id) {
        return databaseManager.setCollected(player, id);
    }

    /** Puts an item back that could not be handed out, and tries again if that fails. */
    public CompletableFuture<Boolean> returnItem(UUID player, long id) {
        return databaseManager.returnCollected(player, id);
    }

    /**
     * Puts goods into the collection that left their owner and cannot be handed out. If that fails, the log has the
     * item, so the team can restore it. The server waits for it when it stops.
     */
    public CompletableFuture<Void> keep(UUID player, HItemStack stack) {
        int quantity = stack.getVanillaStack().getCount();
        String itemId = stack.getItem().getKey().toString();
        ItemStack single = stack.getBukkitStack().asOne();
        String what = quantity + "x " + itemId + " for the collection of " + player + ", item data " + encode(single);
        CompletableFuture<Void> kept = databaseManager.addCollectableItem(player, itemId, serializeUpgrades(stack), single.serializeAsBytes(), quantity)
                .whenComplete((stored, error) -> {
                    if (error != null) {
                        plugin.getLogger().log(Level.SEVERE, (UnknownOutcomeException.is(error) ? "Maybe not stored: " : "Not stored: ") + what, error);
                    }
                });
        plugin.getPendingTrades().add(() -> what, kept, (stored, error) -> {
        });
        return kept;
    }

    /** Pays out the money in the collection and returns how much it was, or 0 if it had to go back there. */
    public CompletableFuture<Long> collectMoney(UUID player) {
        if (!Payments.isAvailable()) {
            return CompletableFuture.completedFuture(0L);
        }
        return databaseManager.takeCollectableMoney(player).thenCompose(amount -> amount <= 0
                ? CompletableFuture.completedFuture(0L)
                : pay(player, amount, "Collected from the auction house").thenApply(paid -> paid ? amount : 0L));
    }

    /* Orders */

    /** The gear that fits the filter, at most {@value MAX_GEAR} pieces. */
    public CompletableFuture<List<SellOrder>> getGear(GearFilter filter) {
        List<String> itemIds = filter.kind() == null ? List.of() : plugin.getLibrary().getItems().stream()
                .filter(item -> AuctionGoods.kind(item) == filter.kind()).map(item -> item.getKey().toString()).toList();
        return databaseManager.getGear(filter, filter.kind() == null, itemIds, MAX_GEAR);
    }

    /**
     * Turns sell orders for gear into single listings and refunds the buy orders for it. Call it once the items are
     * loaded. Does nothing the second time.
     */
    public void sortGear() {
        databaseManager.sortGear(new GearSorting.Goods() {
            @Override
            public AuctionGoods.Traits read(SellOrder order) {
                return AuctionGoods.traits(plugin, order);
            }

            @Override
            public boolean isGear(String itemId) {
                HItem item = plugin.getLibrary().get(itemId);
                return item != null && AuctionGoods.isGear(item);
            }
        }).whenComplete((report, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not sort the gear in the auction house. Old sell orders stay hidden until the next start", error);
                return;
            }
            for (BuyOrder order : report.refunded()) {
                plugin.getLogger().info("Buy order " + order.id() + " of " + order.buyerUuid() + " for " + order.quantity() + "x " + order.itemId()
                        + " cancelled, as gear is sold by the piece. " + order.getTotalPrice() + " herone are in their collection");
            }
            for (long id : report.unreadable()) {
                plugin.getLogger().warning("The item of sell order " + id + " cannot be read. Nobody can buy it, but its owner can cancel it");
            }
            if (report.listings() + report.goods() + report.refunded().size() > 0) {
                plugin.getLogger().info("Auction house: " + report.listings() + " sell orders are single listings now, " + report.goods()
                        + " stay ordinary goods, " + report.refunded().size() + " buy orders for gear were refunded");
            }
        });
    }

    /** All sell orders of an item that is always the same, cheapest first. */
    public CompletableFuture<List<SellOrder>> getListings(String itemId) {
        return databaseManager.getListings(itemId);
    }

    public CompletableFuture<List<SellOrder>> getSellOrders(String itemId, String upgrades) {
        return databaseManager.getSellOrders(itemId, upgrades);
    }

    public CompletableFuture<List<BuyOrder>> getBuyOrders(String itemId, String upgrades) {
        return databaseManager.getBuyOrders(itemId, upgrades);
    }

    public CompletableFuture<List<SellOrder>> getPlayerSellOrders(UUID player) {
        return databaseManager.getPlayerSellOrders(player);
    }

    public CompletableFuture<List<BuyOrder>> getPlayerBuyOrders(UUID player) {
        return databaseManager.getPlayerBuyOrders(player);
    }

    public CompletableFuture<List<String>> getDistinctListedItemIds() {
        return databaseManager.getDistinctListedItemIds();
    }

    public String serializeUpgrades(HItemStack itemStack) {
        return itemStack.getUpgrades().stream()
                .map(upgrade -> upgrade.getUpgrade().getId())
                .sorted()
                .reduce((a, b) -> a + "," + b)
                .orElse("");
    }

    /** The item for the log, so the team can restore it: {@code ItemStack.deserializeBytes(Base64.getDecoder().decode(data))}. */
    public static String encode(ItemStack stack) {
        return Base64.getEncoder().encodeToString(stack.asOne().serializeAsBytes());
    }

    public byte[] serializeItemStack(HItemStack itemStack) {
        return itemStack.getBukkitStack().serializeAsBytes();
    }
}
