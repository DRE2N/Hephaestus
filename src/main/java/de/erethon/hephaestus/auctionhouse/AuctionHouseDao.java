package de.erethon.hephaestus.auctionhouse;

import org.jdbi.v3.sqlobject.config.RegisterConstructorMapper;
import org.jdbi.v3.sqlobject.customizer.Bind;
import org.jdbi.v3.sqlobject.customizer.BindList;
import org.jdbi.v3.sqlobject.statement.GetGeneratedKeys;
import org.jdbi.v3.sqlobject.statement.SqlQuery;
import org.jdbi.v3.sqlobject.statement.SqlUpdate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * DAO interface for auction house database operations.
 */
public interface AuctionHouseDao {

    // Table Creation
    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS ah_sell_orders (
            id BIGSERIAL PRIMARY KEY,
            seller_uuid UUID NOT NULL,
            item_id VARCHAR(255) NOT NULL,
            upgrades TEXT NOT NULL DEFAULT '',
            item_data BYTEA NOT NULL,
            quantity INTEGER NOT NULL,
            price_per_unit INTEGER NOT NULL,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """)
    void createSellOrdersTable();

    @SqlUpdate("""
        CREATE INDEX IF NOT EXISTS idx_sell_orders_item
        ON ah_sell_orders(item_id, upgrades, price_per_unit)
        """)
    void createSellOrdersIndex();

    /** Orders from before this are neither goods nor single pieces until {@link GearSorting} has looked at them. */
    @SqlUpdate("""
        ALTER TABLE ah_sell_orders
            ADD COLUMN IF NOT EXISTS individual BOOLEAN,
            ADD COLUMN IF NOT EXISTS item_level INTEGER NOT NULL DEFAULT 0,
            ADD COLUMN IF NOT EXISTS rarity VARCHAR(32) NOT NULL DEFAULT 'COMMON'
        """)
    void addGearColumns();

    @SqlUpdate("""
        CREATE INDEX IF NOT EXISTS idx_sell_orders_gear
        ON ah_sell_orders(price_per_unit) WHERE individual
        """)
    void createGearIndex();

    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS ah_buy_orders (
            id BIGSERIAL PRIMARY KEY,
            buyer_uuid UUID NOT NULL,
            item_id VARCHAR(255) NOT NULL,
            upgrades TEXT NOT NULL DEFAULT '',
            quantity INTEGER NOT NULL,
            price_per_unit INTEGER NOT NULL,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """)
    void createBuyOrdersTable();

    @SqlUpdate("""
        CREATE INDEX IF NOT EXISTS idx_buy_orders_item
        ON ah_buy_orders(item_id, upgrades, price_per_unit DESC)
        """)
    void createBuyOrdersIndex();

    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS ah_collectable_items (
            id BIGSERIAL PRIMARY KEY,
            player_uuid UUID NOT NULL,
            item_id VARCHAR(255) NOT NULL,
            upgrades TEXT NOT NULL DEFAULT '',
            item_data BYTEA NOT NULL,
            quantity INTEGER NOT NULL,
            collected BOOLEAN DEFAULT FALSE,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """)
    void createCollectableItemsTable();

    @SqlUpdate("""
        CREATE INDEX IF NOT EXISTS idx_collectable_items_player
        ON ah_collectable_items(player_uuid, collected)
        """)
    void createCollectableItemsIndex();

    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS ah_collectable_money (
            player_uuid UUID PRIMARY KEY,
            amount BIGINT NOT NULL DEFAULT 0,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """)
    void createCollectableMoneyTable();

    /** The trades of the last days, see {@link TradeLedger}. */
    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS ah_trades (
            id UUID PRIMARY KEY,
            done BOOLEAN NOT NULL,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        )
        """)
    void createTradesTable();

    @SqlUpdate("DELETE FROM ah_trades WHERE created_at < CURRENT_TIMESTAMP - INTERVAL '14 days'")
    void forgetOldTrades();

    @SqlUpdate("INSERT INTO ah_trades (id, done) VALUES (:id, TRUE)")
    void recordTrade(@Bind("id") UUID id);

    @SqlUpdate("INSERT INTO ah_trades (id, done) VALUES (:id, FALSE) ON CONFLICT (id) DO NOTHING")
    void preventTrade(@Bind("id") UUID id);

    @SqlQuery("SELECT done FROM ah_trades WHERE id = :id")
    boolean isTradeDone(@Bind("id") UUID id);

    // Sell Orders
    @SqlUpdate("""
        INSERT INTO ah_sell_orders (seller_uuid, item_id, upgrades, item_data, quantity, price_per_unit, individual, item_level, rarity)
        VALUES (:sellerUuid, :itemId, :upgrades, :itemData, :quantity, :pricePerUnit, :individual, :itemLevel, :rarity)
        """)
    @GetGeneratedKeys("id")
    long createSellOrder(
            @Bind("sellerUuid") UUID sellerUuid,
            @Bind("itemId") String itemId,
            @Bind("upgrades") String upgrades,
            @Bind("itemData") byte[] itemData,
            @Bind("quantity") int quantity,
            @Bind("pricePerUnit") int pricePerUnit,
            @Bind("individual") boolean individual,
            @Bind("itemLevel") int itemLevel,
            @Bind("rarity") String rarity
    );

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE item_id = :itemId AND upgrades = :upgrades AND individual = FALSE
        ORDER BY price_per_unit ASC, created_at ASC
        LIMIT 1
        """)
    @RegisterConstructorMapper(SellOrder.class)
    Optional<SellOrder> getBestSellOrder(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades);

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE item_id = :itemId AND upgrades = :upgrades AND individual = FALSE
        ORDER BY price_per_unit ASC, created_at ASC
        """)
    @RegisterConstructorMapper(SellOrder.class)
    List<SellOrder> getSellOrders(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades);

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE id = :orderId
        """)
    @RegisterConstructorMapper(SellOrder.class)
    Optional<SellOrder> getSellOrderById(@Bind("orderId") long orderId);

    @SqlUpdate("""
        UPDATE ah_sell_orders
        SET quantity = :quantity
        WHERE id = :orderId
        """)
    void updateSellOrderQuantity(@Bind("orderId") long orderId, @Bind("quantity") int quantity);

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE seller_uuid = :playerUuid
        ORDER BY created_at DESC
        """)
    @RegisterConstructorMapper(SellOrder.class)
    List<SellOrder> getPlayerSellOrders(@Bind("playerUuid") UUID playerUuid);

    @SqlQuery("""
        SELECT DISTINCT item_id
        FROM ah_sell_orders
        WHERE individual = FALSE
        ORDER BY item_id
        """)
    List<String> getDistinctListedItemIds();

    /** @param itemIds only counts if {@code anyItem} is false, and must never be empty */
    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE individual AND item_level BETWEEN :minLevel AND :maxLevel AND price_per_unit <= :maxPrice
            AND (:rarity = '' OR rarity = :rarity) AND (:anyItem OR item_id IN (<itemIds>))
        ORDER BY CASE WHEN :sort = 'CHEAPEST' THEN price_per_unit END ASC,
            CASE WHEN :sort = 'DEAREST' THEN price_per_unit END DESC,
            CASE WHEN :sort = 'LEVEL' THEN item_level END DESC,
            created_at DESC, id DESC
        LIMIT :limit
        """)
    @RegisterConstructorMapper(SellOrder.class)
    List<SellOrder> getGear(@Bind("anyItem") boolean anyItem, @BindList("itemIds") List<String> itemIds,
                            @Bind("minLevel") int minLevel, @Bind("maxLevel") int maxLevel, @Bind("rarity") String rarity,
                            @Bind("maxPrice") int maxPrice, @Bind("sort") String sort, @Bind("limit") int limit);

    // Sorting orders into goods and single pieces

    record OrderKey(long id, String itemId, boolean unsorted) {
    }

    @SqlQuery("SELECT id, item_id, individual IS NULL AS unsorted FROM ah_sell_orders WHERE individual IS DISTINCT FROM TRUE ORDER BY id")
    @RegisterConstructorMapper(OrderKey.class)
    List<OrderKey> getOrdersThatAreNotGear();

    @SqlUpdate("UPDATE ah_sell_orders SET individual = :individual, item_level = :itemLevel, rarity = :rarity WHERE id = :orderId")
    void sortSellOrder(@Bind("orderId") long orderId, @Bind("individual") boolean individual,
                       @Bind("itemLevel") int itemLevel, @Bind("rarity") String rarity);

    @SqlQuery("SELECT DISTINCT item_id FROM ah_buy_orders")
    List<String> getDistinctWantedItemIds();

    @SqlQuery("SELECT * FROM ah_buy_orders WHERE item_id = :itemId ORDER BY id FOR UPDATE")
    @RegisterConstructorMapper(BuyOrder.class)
    List<BuyOrder> lockBuyOrders(@Bind("itemId") String itemId);

    // Buy Orders
    @SqlUpdate("""
        INSERT INTO ah_buy_orders (buyer_uuid, item_id, upgrades, quantity, price_per_unit)
        VALUES (:buyerUuid, :itemId, :upgrades, :quantity, :pricePerUnit)
        """)
    @GetGeneratedKeys("id")
    long createBuyOrder(
            @Bind("buyerUuid") UUID buyerUuid,
            @Bind("itemId") String itemId,
            @Bind("upgrades") String upgrades,
            @Bind("quantity") int quantity,
            @Bind("pricePerUnit") int pricePerUnit
    );

    @SqlQuery("""
        SELECT id, buyer_uuid, item_id, upgrades, quantity, price_per_unit, created_at
        FROM ah_buy_orders
        WHERE item_id = :itemId AND upgrades = :upgrades
        ORDER BY price_per_unit DESC, created_at ASC
        LIMIT 1
        """)
    @RegisterConstructorMapper(BuyOrder.class)
    Optional<BuyOrder> getBestBuyOrder(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades);

    @SqlQuery("""
        SELECT id, buyer_uuid, item_id, upgrades, quantity, price_per_unit, created_at
        FROM ah_buy_orders
        WHERE item_id = :itemId AND upgrades = :upgrades
        ORDER BY price_per_unit DESC, created_at ASC
        """)
    @RegisterConstructorMapper(BuyOrder.class)
    List<BuyOrder> getBuyOrders(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades);

    @SqlQuery("""
        SELECT id, buyer_uuid, item_id, upgrades, quantity, price_per_unit, created_at
        FROM ah_buy_orders
        WHERE id = :orderId
        """)
    @RegisterConstructorMapper(BuyOrder.class)
    Optional<BuyOrder> getBuyOrderById(@Bind("orderId") long orderId);

    @SqlUpdate("""
        UPDATE ah_buy_orders
        SET quantity = :quantity
        WHERE id = :orderId
        """)
    void updateBuyOrderQuantity(@Bind("orderId") long orderId, @Bind("quantity") int quantity);

    @SqlQuery("""
        SELECT id, buyer_uuid, item_id, upgrades, quantity, price_per_unit, created_at
        FROM ah_buy_orders
        WHERE buyer_uuid = :playerUuid
        ORDER BY created_at DESC
        """)
    @RegisterConstructorMapper(BuyOrder.class)
    List<BuyOrder> getPlayerBuyOrders(@Bind("playerUuid") UUID playerUuid);

    // Collectable Items
    @SqlUpdate("""
        INSERT INTO ah_collectable_items (player_uuid, item_id, upgrades, item_data, quantity)
        VALUES (:playerUuid, :itemId, :upgrades, :itemData, :quantity)
        """)
    void addCollectableItem(
            @Bind("playerUuid") UUID playerUuid,
            @Bind("itemId") String itemId,
            @Bind("upgrades") String upgrades,
            @Bind("itemData") byte[] itemData,
            @Bind("quantity") int quantity
    );

    @SqlQuery("""
        SELECT id, player_uuid, item_id, upgrades, item_data, quantity, created_at
        FROM ah_collectable_items
        WHERE player_uuid = :playerUuid AND collected = FALSE
        ORDER BY created_at DESC
        """)
    @RegisterConstructorMapper(CollectableItem.class)
    List<CollectableItem> getCollectableItems(@Bind("playerUuid") UUID playerUuid);

    // Collectable Money
    @SqlUpdate("""
        INSERT INTO ah_collectable_money (player_uuid, amount, updated_at)
        VALUES (:playerUuid, :amount, CURRENT_TIMESTAMP)
        ON CONFLICT (player_uuid)
        DO UPDATE SET
            amount = ah_collectable_money.amount + :amount,
            updated_at = CURRENT_TIMESTAMP
        """)
    void addCollectableMoney(@Bind("playerUuid") UUID playerUuid, @Bind("amount") long amount);

    @SqlQuery("""
        SELECT COALESCE((
            SELECT amount
            FROM ah_collectable_money
            WHERE player_uuid = :playerUuid
        ), 0)
        """)
    long getCollectableMoney(@Bind("playerUuid") UUID playerUuid);

    // Trades. The rows stay locked until the transaction ends, so nothing can be sold or collected twice.

    @SqlQuery("SELECT * FROM ah_sell_orders WHERE id = :orderId FOR UPDATE")
    @RegisterConstructorMapper(SellOrder.class)
    Optional<SellOrder> lockSellOrder(@Bind("orderId") long orderId);

    @SqlQuery("SELECT * FROM ah_buy_orders WHERE id = :orderId FOR UPDATE")
    @RegisterConstructorMapper(BuyOrder.class)
    Optional<BuyOrder> lockBuyOrder(@Bind("orderId") long orderId);

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE item_id = :itemId AND upgrades = :upgrades AND individual = FALSE AND price_per_unit <= :price AND seller_uuid <> :buyer
        ORDER BY price_per_unit ASC, created_at ASC
        LIMIT 1 FOR UPDATE
        """)
    @RegisterConstructorMapper(SellOrder.class)
    Optional<SellOrder> lockCheapestSellOrder(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades,
                                              @Bind("price") int price, @Bind("buyer") UUID buyer);

    @SqlQuery("""
        SELECT * FROM ah_buy_orders
        WHERE item_id = :itemId AND upgrades = :upgrades AND price_per_unit >= :price AND buyer_uuid <> :seller
        ORDER BY price_per_unit DESC, created_at ASC
        LIMIT 1 FOR UPDATE
        """)
    @RegisterConstructorMapper(BuyOrder.class)
    Optional<BuyOrder> lockHighestBuyOrder(@Bind("itemId") String itemId, @Bind("upgrades") String upgrades,
                                           @Bind("price") int price, @Bind("seller") UUID seller);

    @SqlUpdate("DELETE FROM ah_sell_orders WHERE id = :orderId")
    void deleteSellOrder(@Bind("orderId") long orderId);

    @SqlUpdate("DELETE FROM ah_buy_orders WHERE id = :orderId")
    void deleteBuyOrder(@Bind("orderId") long orderId);

    @SqlQuery("""
        SELECT * FROM ah_sell_orders
        WHERE item_id = :itemId AND individual = FALSE
        ORDER BY price_per_unit ASC, created_at ASC
        """)
    @RegisterConstructorMapper(SellOrder.class)
    List<SellOrder> getListings(@Bind("itemId") String itemId);

    @SqlUpdate("""
        UPDATE ah_collectable_items SET collected = :collected
        WHERE id = :id AND player_uuid = :playerUuid AND collected <> :collected
        """)
    int setCollected(@Bind("id") long id, @Bind("playerUuid") UUID playerUuid, @Bind("collected") boolean collected);

    @SqlQuery("SELECT amount FROM ah_collectable_money WHERE player_uuid = :playerUuid FOR UPDATE")
    Optional<Long> lockCollectableMoney(@Bind("playerUuid") UUID playerUuid);

    @SqlUpdate("""
        UPDATE ah_collectable_money SET amount = 0, updated_at = CURRENT_TIMESTAMP
        WHERE player_uuid = :playerUuid
        """)
    void clearCollectableMoney(@Bind("playerUuid") UUID playerUuid);
}
