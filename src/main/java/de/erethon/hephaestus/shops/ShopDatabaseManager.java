package de.erethon.hephaestus.shops;

import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.utils.DatabaseWorkers;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Database manager for the shop system.
 * Handles all database operations for shop stock management.
 */
public class ShopDatabaseManager extends EDatabaseManager {

    /** Also the number of threads, as each of them uses one connection at a time. */
    public static final int CONNECTIONS = 2;

    public ShopDatabaseManager(BedrockDBConnection connection) {
        super(connection, new DatabaseWorkers("shop", CONNECTIONS));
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
                    ShopDao dao = handle.attach(ShopDao.class);
                    dao.createShopPlayerStockTable();
                    dao.createShopPlayerStockIndex();
                });
            } catch (Exception e) {
                throw new RuntimeException("Failed to initialize shop database schema", e);
            }
        }, asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
        // No custom mappers needed for now
    }

    // Stock Management

    /** What is left for the player. Fills the stock up first if it is new or the time has come. */
    public CompletableFuture<Integer> getCurrentStock(UUID playerUuid, String shopId, String itemId, int restockAmount, long restockMillis) {
        return queryAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            Optional<ShopDao.Stock> stock = dao.findStock(playerUuid, shopId, itemId);
            // Empty times count as new, as they always did
            if (stock.isEmpty() || stock.get().lastRestock() == null) {
                dao.setPlayerStock(playerUuid, shopId, itemId, restockAmount);
                return restockAmount;
            }
            if (System.currentTimeMillis() - stock.get().lastRestock().getTime() >= restockMillis) {
                dao.restockPlayer(playerUuid, shopId, itemId, restockAmount);
                return restockAmount;
            }
            return stock.get().remainingStock();
        });
    }

    public CompletableFuture<Integer> getPlayerStock(UUID playerUuid, String shopId, String itemId) {
        return queryAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            return dao.getPlayerStock(playerUuid, shopId, itemId).orElse(0);
        });
    }

    public CompletableFuture<Void> setPlayerStock(UUID playerUuid, String shopId, String itemId, int stock) {
        return executeAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            dao.setPlayerStock(playerUuid, shopId, itemId, stock);
        });
    }

    /**
     * Takes the amount from what is left for the player, unless that is too little. The menu that asked may show
     * an older stock than the database has.
     *
     * @return -1 if it was taken, otherwise what is left
     */
    public CompletableFuture<Integer> decreasePlayerStock(UUID playerUuid, String shopId, String itemId, int amount) {
        return queryAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            if (dao.decreasePlayerStock(playerUuid, shopId, itemId, amount) > 0) {
                return -1;
            }
            return dao.getPlayerStock(playerUuid, shopId, itemId).orElse(0);
        });
    }

    public CompletableFuture<Optional<java.sql.Timestamp>> getLastRestockTime(UUID playerUuid, String shopId, String itemId) {
        return queryAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            return dao.getLastRestockTime(playerUuid, shopId, itemId);
        });
    }

    public CompletableFuture<Void> restockPlayer(UUID playerUuid, String shopId, String itemId, int stock) {
        return executeAsync(handle -> {
            ShopDao dao = handle.attach(ShopDao.class);
            dao.restockPlayer(playerUuid, shopId, itemId, stock);
        });
    }
}

