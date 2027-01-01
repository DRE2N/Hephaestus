package de.erethon.hephaestus.auctionhouse;

import org.jetbrains.annotations.Nullable;

import java.sql.Timestamp;
import java.util.UUID;

/**
 * Represents a sell order in the auction house.
 * A player listing an item for sale.
 */
public record SellOrder(
        long id,
        UUID sellerUuid,
        String itemId,
        String upgrades,
        byte[] itemData,
        int quantity,
        int pricePerUnit,
        Timestamp createdAt,
        /** A single piece that differs from others with its ID. Null until {@link GearSorting} has looked at it. */
        @Nullable Boolean individual,
        int itemLevel,
        String rarity
) {
    public long getTotalPrice() {
        return (long) quantity * pricePerUnit;
    }

    public boolean isGear() {
        return Boolean.TRUE.equals(individual);
    }
}

