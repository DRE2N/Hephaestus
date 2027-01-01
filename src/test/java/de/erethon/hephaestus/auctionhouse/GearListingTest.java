package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.TestDatabase;
import de.erethon.hephaestus.items.HRarity;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "TEST_DATABASE_URL", matches = ".+")
class GearListingTest {

    private static final GearSorting.Goods GOODS = new GearSorting.Goods() {
        @Override
        public AuctionGoods.Traits read(SellOrder order) {
            return order.itemId().equals("broken") ? null : new AuctionGoods.Traits(isGear(order.itemId()), order.itemData()[0], HRarity.RARE);
        }

        @Override
        public boolean isGear(String itemId) {
            return itemId.equals("sword");
        }
    };

    private final UUID seller = UUID.randomUUID();
    private final UUID buyer = UUID.randomUUID();
    private Jdbi jdbi;

    @BeforeEach
    void createTables() {
        jdbi = TestDatabase.create();
        jdbi.useExtension(AuctionHouseDao.class, dao -> {
            dao.createSellOrdersTable();
            dao.addGearColumns();
            dao.createGearIndex();
            dao.createBuyOrdersTable();
            dao.createCollectableItemsTable();
            dao.createCollectableMoneyTable();
        });
    }

    /** As a server wrote it before there was gear. */
    private long oldSellOrder(String itemId, int level, int price) {
        return jdbi.withHandle(handle -> handle.createQuery("INSERT INTO ah_sell_orders (seller_uuid, item_id, upgrades, item_data, quantity, price_per_unit)"
                        + " VALUES (:seller, :item, '', :data, 1, :price) RETURNING id")
                .bind("seller", seller).bind("item", itemId).bind("data", new byte[]{(byte) level}).bind("price", price).mapTo(Long.class).one());
    }

    private GearSorting.Report sort() {
        return jdbi.inTransaction(handle -> GearSorting.run(handle.attach(AuctionHouseDao.class), GOODS));
    }

    @Test
    void sortsOldOrdersOnce() {
        long sword = oldSellOrder("sword", 12, 300);
        long bar = oldSellOrder("bar", 0, 5);
        long broken = oldSellOrder("broken", 0, 9);
        jdbi.useExtension(AuctionHouseDao.class, dao -> {
            dao.createBuyOrder(buyer, "sword", "", 2, 100);
            dao.createBuyOrder(buyer, "bar", "", 10, 3);
        });

        GearSorting.Report first = sort();
        assertEquals(1, first.listings());
        assertEquals(1, first.goods());
        assertEquals(List.of(broken), first.unreadable());
        assertEquals(1, first.refunded().size());
        GearSorting.Report second = sort();
        assertEquals(0, second.listings() + second.goods() + second.refunded().size());

        jdbi.useExtension(AuctionHouseDao.class, dao -> {
            assertEquals(200, dao.getCollectableMoney(buyer));
            assertEquals(List.of("bar"), dao.getPlayerBuyOrders(buyer).stream().map(BuyOrder::itemId).toList());
            SellOrder listing = dao.getSellOrderById(sword).orElseThrow();
            assertTrue(listing.isGear());
            assertEquals(12, listing.itemLevel());
            assertEquals("RARE", listing.rarity());
            assertEquals(300, listing.pricePerUnit());
            assertTrue(dao.getBestSellOrder("sword", "").isEmpty());
            assertEquals(bar, dao.getBestSellOrder("bar", "").orElseThrow().id());
            assertNull(dao.getSellOrderById(broken).orElseThrow().individual());
            assertEquals(List.of("bar"), dao.getDistinctListedItemIds());
        });
    }

    @Test
    void findsGearByItsValues() {
        long low = oldSellOrder("sword", 3, 50);
        long high = oldSellOrder("sword", 12, 300);
        sort();
        jdbi.useExtension(AuctionHouseDao.class, dao -> {
            assertEquals(List.of(high, low), ids(dao.getGear(true, List.of(""), 0, 99, "", 1000, "LEVEL", 10)));
            assertEquals(List.of(low, high), ids(dao.getGear(false, List.of("sword"), 0, 99, "RARE", 1000, "CHEAPEST", 10)));
            assertEquals(List.of(high), ids(dao.getGear(true, List.of(""), 10, 15, "", 1000, "NEWEST", 10)));
            assertEquals(List.of(low), ids(dao.getGear(true, List.of(""), 0, 99, "", 100, "DEAREST", 10)));
            assertTrue(dao.getGear(false, List.of("bow"), 0, 99, "", 1000, "CHEAPEST", 10).isEmpty());
        });
    }

    private static List<Long> ids(List<SellOrder> orders) {
        return orders.stream().map(SellOrder::id).toList();
    }

    @Test
    void onlyOneOfTwoBuyersGetsThePiece() {
        long sword = oldSellOrder("sword", 12, 300);
        sort();
        UUID other = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(2);
        CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> buy(sword, buyer, start));
        CompletableFuture<Boolean> second = CompletableFuture.supplyAsync(() -> buy(sword, other, start));
        assertNotEquals(first.join(), second.join());
        jdbi.useExtension(AuctionHouseDao.class, dao -> {
            assertEquals(1, dao.getCollectableItems(buyer).size() + dao.getCollectableItems(other).size());
            assertEquals(300, dao.getCollectableMoney(seller));
            assertTrue(dao.getSellOrderById(sword).isEmpty());
        });
        assertFalse(buy(sword, buyer, new CountDownLatch(1)));
    }

    private boolean buy(long orderId, UUID player, CountDownLatch start) {
        return jdbi.inTransaction(handle -> {
            AuctionHouseDao dao = handle.attach(AuctionHouseDao.class);
            start.countDown();
            try {
                start.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return AuctionHouseDatabaseManager.take(dao, orderId, player, 1);
        });
    }
}
