package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import de.erethon.tyche.TychePlugin;
import de.erethon.tyche.models.OwnerType;
import org.bukkit.Bukkit;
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
 * the collection of their owner. Orders match at the price of the one that was there first.
 */
public class AuctionHouseManager {

    public static final int MAX_PRICE = 1_000_000;
    public static final int MAX_QUANTITY = 9_999;
    private static final String CURRENCY = "herone";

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
                        serializeItemStack(stack), quantity, pricePerUnit)
                .thenApply(order -> OrderResult.of(order.isPresent() ? Outcome.LISTED : Outcome.SOLD, order.orElse(-1L)))
                .exceptionally(error -> unknown(player, quantity + "x " + stack.getItem().getKey() + ", item data " + encode(stack.getBukkitStack()) + ",", error));
    }

    /** Charges the player, buys from matching sell orders and leaves a buy order for the rest. */
    public CompletableFuture<OrderResult> createBuyOrder(UUID player, String itemId, int quantity, int pricePerUnit) {
        if (quantity < 1 || quantity > MAX_QUANTITY || pricePerUnit < 1 || pricePerUnit > MAX_PRICE) {
            return done(Outcome.INVALID);
        }
        return paid(player, (long) quantity * pricePerUnit, itemId, () -> databaseManager.order(player, itemId, "", quantity, pricePerUnit)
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
            return paid(player, (long) quantity * order.pricePerUnit(), order.itemId(),
                    () -> databaseManager.takeFromSellOrder(orderId, player, quantity)
                            .thenApply(taken -> OrderResult.of(taken ? Outcome.BOUGHT : Outcome.GONE, orderId)));
        });
    }

    /** Buys from the cheapest sell order, at most as much as it has. */
    public CompletableFuture<OrderResult> instantBuy(UUID player, String itemId, String upgrades, int quantity) {
        return databaseManager.getBestSellOrder(itemId, upgrades).thenCompose(order -> order
                .map(best -> buy(player, best.id(), Math.min(quantity, best.quantity())))
                .orElseGet(() -> done(Outcome.GONE)));
    }

    private CompletableFuture<OrderResult> paid(UUID player, long price, String itemId, Supplier<CompletableFuture<OrderResult>> trade) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Tyche")) {
            return done(Outcome.NO_ECONOMY);
        }
        return TychePlugin.getEconomyService().withdraw(player, OwnerType.PLAYER, CURRENCY, price, "Auction house: " + itemId, player)
                .handle((transaction, error) -> error == null)
                .thenCompose(charged -> {
                    if (!charged) {
                        return done(Outcome.FUNDS);
                    }
                    return trade.get().exceptionally(error -> unknown(player, price + " " + CURRENCY + " for " + itemId, error)).handle((result, error) -> {
                        if (error == null && (result.success() || result.outcome() == Outcome.UNKNOWN)) {
                            return CompletableFuture.completedFuture(result);
                        }
                        CompletableFuture<OrderResult> outcome = error == null ? CompletableFuture.completedFuture(result)
                                : CompletableFuture.failedFuture(error);
                        return deposit(player, price, "Auction house refund: " + itemId).thenCompose(v -> outcome);
                    }).thenCompose(next -> next);
                });
    }

    /** @throws CompletionException the error, if it is certain that nothing changed */
    private OrderResult unknown(UUID player, String given, Throwable error) {
        if (!UnknownOutcomeException.is(error)) {
            throw error instanceof CompletionException known ? known : new CompletionException(error);
        }
        plugin.getLogger().log(Level.SEVERE, player + " gave " + given + " and may have got nothing for it", error);
        return OrderResult.of(Outcome.UNKNOWN, -1);
    }

    private CompletableFuture<Void> deposit(UUID player, long amount, String reason) {
        return TychePlugin.getEconomyService().deposit(player, OwnerType.PLAYER, CURRENCY, amount, reason, player)
                .handle((transaction, error) -> {
                    if (error == null) {
                        return CompletableFuture.<Void>completedFuture(null);
                    }
                    plugin.getLogger().log(Level.WARNING, "Could not pay " + amount + " to " + player + ", it waits in their collection", error);
                    return databaseManager.addCollectableMoney(player, amount);
                }).thenCompose(next -> next);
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

    /** Pays out the money in the collection and returns how much it was. */
    public CompletableFuture<Long> collectMoney(UUID player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Tyche")) {
            return CompletableFuture.completedFuture(0L);
        }
        return databaseManager.takeCollectableMoney(player).thenCompose(amount -> amount <= 0
                ? CompletableFuture.completedFuture(0L)
                : deposit(player, amount, "Collected from the auction house").thenApply(v -> amount));
    }

    /* Orders */

    /** All sell orders of an item, whatever upgrades it carries, cheapest first. */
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
