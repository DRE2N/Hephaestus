package de.erethon.hephaestus.auctionhouse;

import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.utils.DatabaseWorkers;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Database manager for the auction house system.
 * Handles all database operations for buy orders, sell orders, and collectables.
 */
public class AuctionHouseDatabaseManager extends EDatabaseManager {

    /** Also the number of threads, as each of them uses one connection at a time. */
    public static final int CONNECTIONS = 4;

    public AuctionHouseDatabaseManager(BedrockDBConnection connection) {
        super(connection, new DatabaseWorkers("auction", CONNECTIONS));
    }

    /** Blocks until everything is written. */
    @Override
    public void close() {
        DatabaseWorkers.close((DatabaseWorkers) asyncExecutor, dataSource, Hephaestus.INSTANCE.getLogger());
    }

    @Override
    protected CompletableFuture<Void> initializeSchema() {
        return CompletableFuture.runAsync(() -> {
            try {
                jdbi.useHandle(handle -> {
                    AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
                    dao.createSellOrdersTable();
                    dao.createSellOrdersIndex();
                    dao.addGearColumns();
                    dao.createGearIndex();
                    dao.createBuyOrdersTable();
                    dao.createBuyOrdersIndex();
                    dao.createCollectableItemsTable();
                    dao.createCollectableItemsIndex();
                    dao.createCollectableMoneyTable();
                    dao.createTradesTable();
                    dao.forgetOldTrades();
                });
            } catch (Exception e) {
                throw new RuntimeException("Failed to initialize auction house database schema", e);
            }
        }, asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
        // No custom mappers needed for now
    }

    // Sell Orders
    public CompletableFuture<Optional<SellOrder>> getBestSellOrder(String itemId, String upgrades) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getBestSellOrder(itemId, upgrades);
        });
    }

    public CompletableFuture<List<SellOrder>> getSellOrders(String itemId, String upgrades) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getSellOrders(itemId, upgrades);
        });
    }

    public CompletableFuture<Optional<SellOrder>> getSellOrderById(long orderId) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getSellOrderById(orderId);
        });
    }

    public CompletableFuture<List<SellOrder>> getPlayerSellOrders(UUID playerUuid) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getPlayerSellOrders(playerUuid);
        });
    }

    public CompletableFuture<List<String>> getDistinctListedItemIds() {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getDistinctListedItemIds();
        });
    }

    // Buy Orders
    public CompletableFuture<List<BuyOrder>> getBuyOrders(String itemId, String upgrades) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getBuyOrders(itemId, upgrades);
        });
    }

    public CompletableFuture<List<BuyOrder>> getPlayerBuyOrders(UUID playerUuid) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getPlayerBuyOrders(playerUuid);
        });
    }

    // Collectable Items
    /** Tries again if the database is away for a moment. */
    public CompletableFuture<Void> addCollectableItem(UUID playerUuid, String itemId, String upgrades, byte[] itemData, int quantity) {
        return trades.keepTrying(dao -> {
            dao.addCollectableItem(playerUuid, itemId, upgrades, itemData, quantity);
            return null;
        });
    }

    public CompletableFuture<List<CollectableItem>> getCollectableItems(UUID playerUuid) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getCollectableItems(playerUuid);
        });
    }

    // Collectable Money
    /** Tries again if the database is away for a moment. */
    public CompletableFuture<Void> addCollectableMoney(UUID playerUuid, long amount) {
        return trades.keepTrying(dao -> {
            dao.addCollectableMoney(playerUuid, amount);
            return null;
        });
    }

    public CompletableFuture<Long> getCollectableMoney(UUID playerUuid) {
        return queryAsync(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            return dao.getCollectableMoney(playerUuid);
        });
    }

    public CompletableFuture<List<SellOrder>> getListings(String itemId) {
        return queryAsync(handle -> handle.attach(AuctionHouseDao.class).getListings(itemId));
    }

    public CompletableFuture<List<SellOrder>> getGear(GearFilter filter, boolean anyItem, List<String> itemIds, int limit) {
        if (!anyItem && itemIds.isEmpty()) {
            return CompletableFuture.completedFuture(List.of());
        }
        return queryAsync(handle -> handle.attach(AuctionHouseDao.class).getGear(anyItem, anyItem ? List.of("") : itemIds,
                filter.minLevel(), filter.maxLevel(), filter.rarity() == null ? "" : filter.rarity().name(),
                filter.maxPrice(), filter.sort().name(), limit));
    }

    /** Can run again at any time, it only touches what is not where it belongs. */
    CompletableFuture<GearSorting.Report> sortGear(GearSorting.Goods goods) {
        return trades.trade(dao -> GearSorting.run(dao, goods));
    }

    // Trades: each one is a single transaction, and an error means that nothing changed

    private final TradeLedger trades = new TradeLedger(new TradeLedger.Database() {
        @Override
        public <T> CompletableFuture<T> transaction(Function<AuctionHouseDao, T> change) {
            return transactionAsync(handle -> change.apply(handle.attach(AuctionHouseDao.class)));
        }
    }, 250);

    /** Moves items from a sell order to the buyer and their price to the seller, or changes nothing if they are gone. */
    CompletableFuture<Boolean> takeFromSellOrder(long orderId, UUID buyer, int quantity) {
        return trades.trade(dao -> take(dao, orderId, buyer, quantity));
    }

    static boolean take(AuctionHouseDao dao, long orderId, UUID buyer, int quantity) {
        Optional<SellOrder> order = dao.lockSellOrder(orderId);
        if (order.isEmpty() || order.get().quantity() < quantity) {
            return false;
        }
        take(dao, order.get(), buyer, quantity);
        return true;
    }

    /**
     * Sells to the buy orders that pay enough, best first, and lists what is left. Gear is only listed.
     *
     * @return the new order, or empty if everything was sold
     */
    CompletableFuture<Optional<Long>> sell(UUID seller, String itemId, String upgrades, byte[] itemData, int quantity, int price,
                                           AuctionGoods.Traits traits) {
        return trades.trade(dao -> {
            int left = quantity;
            long earned = 0;
            Optional<BuyOrder> best;
            while (!traits.individual() && left > 0 && (best = dao.lockHighestBuyOrder(itemId, upgrades, price, seller)).isPresent()) {
                BuyOrder order = best.get();
                int sold = Math.min(left, order.quantity());
                dao.addCollectableItem(order.buyerUuid(), itemId, upgrades, itemData, sold);
                if (sold == order.quantity()) {
                    dao.deleteBuyOrder(order.id());
                } else {
                    dao.updateBuyOrderQuantity(order.id(), order.quantity() - sold);
                }
                earned += (long) sold * order.pricePerUnit();
                left -= sold;
            }
            if (earned > 0) {
                dao.addCollectableMoney(seller, earned);
            }
            return left == 0 ? Optional.<Long>empty()
                    : Optional.of(dao.createSellOrder(seller, itemId, upgrades, itemData, left, price,
                            traits.individual(), traits.level(), traits.rarity().name()));
        });
    }

    /**
     * Buys from the sell orders that are cheap enough and leaves an order for the rest. The buyer has already
     * paid the full price; what the sellers wanted less goes to their collection.
     *
     * @return the new order, or empty if everything was bought
     */
    CompletableFuture<Optional<Long>> order(UUID buyer, String itemId, String upgrades, int quantity, int price) {
        return trades.trade(dao -> {
            int left = quantity;
            long saved = 0;
            Optional<SellOrder> best;
            while (left > 0 && (best = dao.lockCheapestSellOrder(itemId, upgrades, price, buyer)).isPresent()) {
                SellOrder order = best.get();
                int bought = Math.min(left, order.quantity());
                take(dao, order, buyer, bought);
                saved += (long) bought * (price - order.pricePerUnit());
                left -= bought;
            }
            if (saved > 0) {
                dao.addCollectableMoney(buyer, saved);
            }
            return left == 0 ? Optional.<Long>empty() : Optional.of(dao.createBuyOrder(buyer, itemId, upgrades, left, price));
        });
    }

    private static void take(AuctionHouseDao dao, SellOrder order, UUID buyer, int quantity) {
        if (quantity == order.quantity()) {
            dao.deleteSellOrder(order.id());
        } else {
            dao.updateSellOrderQuantity(order.id(), order.quantity() - quantity);
        }
        dao.addCollectableItem(buyer, order.itemId(), order.upgrades(), order.itemData(), quantity);
        dao.addCollectableMoney(order.sellerUuid(), (long) quantity * order.pricePerUnit());
    }

    /** Puts the unsold items into the seller's collection. */
    CompletableFuture<Boolean> cancelSellOrder(UUID seller, long orderId) {
        return trades.trade(dao -> {
            Optional<SellOrder> order = dao.lockSellOrder(orderId).filter(found -> found.sellerUuid().equals(seller));
            order.ifPresent(found -> {
                dao.deleteSellOrder(orderId);
                dao.addCollectableItem(seller, found.itemId(), found.upgrades(), found.itemData(), found.quantity());
            });
            return order.isPresent();
        });
    }

    /** Puts the unspent money into the buyer's collection. */
    CompletableFuture<Boolean> cancelBuyOrder(UUID buyer, long orderId) {
        return trades.trade(dao -> {
            Optional<BuyOrder> order = dao.lockBuyOrder(orderId).filter(found -> found.buyerUuid().equals(buyer));
            order.ifPresent(found -> {
                dao.deleteBuyOrder(orderId);
                dao.addCollectableMoney(buyer, found.getTotalPrice());
            });
            return order.isPresent();
        });
    }

    /** @return true if this call changed it, so only one of several clicks gets the item */
    CompletableFuture<Boolean> setCollected(UUID player, long id) {
        return trades.trade(dao -> dao.setCollected(id, player, true) > 0);
    }

    CompletableFuture<Boolean> returnCollected(UUID player, long id) {
        return trades.keepTrying(dao -> dao.setCollected(id, player, false) > 0);
    }

    /** Empties the money in the collection and returns how much it was. */
    CompletableFuture<Long> takeCollectableMoney(UUID player) {
        return trades.trade(dao -> {
            long amount = dao.lockCollectableMoney(player).orElse(0L);
            if (amount > 0) {
                dao.clearCollectableMoney(player);
            }
            return amount;
        });
    }
}
