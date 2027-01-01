package de.erethon.hephaestus.auctionhouse;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Puts orders where they belong: gear into single listings, and money for gear back to those who ordered any. */
final class GearSorting {

    interface Goods {

        /** What the item of the order is, or null if nobody can tell. */
        @Nullable AuctionGoods.Traits read(SellOrder order);

        boolean isGear(String itemId);
    }

    /**
     * @param listings   sell orders that became single listings
     * @param goods      sell orders that stay in the order book
     * @param unreadable sell orders that stay hidden
     */
    record Report(int listings, int goods, List<Long> unreadable, List<BuyOrder> refunded) {
    }

    private GearSorting() {
    }

    /** All in one transaction. Sorted orders are only looked at again if their item became gear since then. */
    static Report run(AuctionHouseDao dao, Goods goods) {
        int listings = 0;
        int ordinary = 0;
        List<Long> unreadable = new ArrayList<>();
        for (AuctionHouseDao.OrderKey key : dao.getOrdersThatAreNotGear()) {
            if (!key.unsorted() && !goods.isGear(key.itemId())) {
                continue;
            }
            SellOrder order = dao.lockSellOrder(key.id()).orElse(null);
            if (order == null) {
                continue;
            }
            AuctionGoods.Traits traits = goods.read(order);
            if (traits == null) {
                unreadable.add(key.id());
                continue;
            }
            dao.sortSellOrder(key.id(), traits.individual(), traits.level(), traits.rarity().name());
            if (traits.individual()) {
                listings++;
            } else {
                ordinary++;
            }
        }
        List<BuyOrder> refunded = new ArrayList<>();
        for (String itemId : dao.getDistinctWantedItemIds()) {
            if (!goods.isGear(itemId)) {
                continue;
            }
            for (BuyOrder order : dao.lockBuyOrders(itemId)) {
                dao.deleteBuyOrder(order.id());
                dao.addCollectableMoney(order.buyerUuid(), order.getTotalPrice());
                refunded.add(order);
            }
        }
        return new Report(listings, ordinary, unreadable, refunded);
    }
}
