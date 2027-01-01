package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.items.HRarity;
import org.jetbrains.annotations.Nullable;

/** Which pieces of gear a player wants to see. Null means that it does not matter. */
public record GearFilter(@Nullable AuctionGoods.Kind kind, int minLevel, int maxLevel, @Nullable HRarity rarity, int maxPrice, Sort sort) {

    public enum Sort {
        CHEAPEST, DEAREST, LEVEL, NEWEST
    }

    public static final GearFilter ALL = new GearFilter(null, 0, Integer.MAX_VALUE, null, AuctionHouseManager.MAX_PRICE, Sort.CHEAPEST);

    public GearFilter withKind(@Nullable AuctionGoods.Kind kind) {
        return new GearFilter(kind, minLevel, maxLevel, rarity, maxPrice, sort);
    }

    public GearFilter withLevels(int min, int max) {
        return new GearFilter(kind, min, max, rarity, maxPrice, sort);
    }

    public GearFilter withRarity(@Nullable HRarity rarity) {
        return new GearFilter(kind, minLevel, maxLevel, rarity, maxPrice, sort);
    }

    public GearFilter withMaxPrice(int maxPrice) {
        return new GearFilter(kind, minLevel, maxLevel, rarity, maxPrice, sort);
    }

    public GearFilter withSort(Sort sort) {
        return new GearFilter(kind, minLevel, maxLevel, rarity, maxPrice, sort);
    }
}
