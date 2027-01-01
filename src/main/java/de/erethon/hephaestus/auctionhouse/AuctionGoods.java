package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/** Tells goods that are all the same from single pieces. */
public final class AuctionGoods {

    /** What a piece is worn or used as, for the filters. */
    public enum Kind {
        WEAPON, HEAD, CHEST, LEGS, FEET, JEWELRY, ORB, TOOL, OTHER;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What the auction house remembers about an item, so it can search without reading the item. */
    public record Traits(boolean individual, int level, HRarity rarity) {
    }

    private AuctionGoods() {
    }

    /**
     * Whether the buyer has to see exactly this item. True for all gear, and for anything else that is not the same as
     * a new item of its kind: with a level, a rarity, a name, wear or something inside.
     */
    public static boolean isIndividual(HItemStack stack) {
        HItem item = stack.getItem();
        if (isGear(item)) {
            return true;
        }
        // Both built again, so goods from before a change of their item file are still the same as new ones
        return !ItemStack.isSameItemSameComponents(HItemStack.refreshed(item, item.createStack().getVanillaStack()),
                HItemStack.refreshed(item, stack.getVanillaStack()));
    }

    /** Whether all items of this kind are single pieces, so nobody can order "one of them". */
    public static boolean isGear(HItem item) {
        return item.isOrbItem() || item.hasBaseAttributes() || !item.getSocketColors().isEmpty() || isJewelry(item) || isWeapon(item)
                || plain(item).has(DataComponents.MAX_DAMAGE);
    }

    public static Traits traits(HItemStack stack) {
        return new Traits(isIndividual(stack), stack.getItemLevel(), stack.getRarity());
    }

    /** The traits of a stored item, or null if it can no longer be read. */
    static @Nullable Traits traits(Hephaestus plugin, SellOrder order) {
        try {
            HItemStack stack = plugin.getLibrary().get(org.bukkit.inventory.ItemStack.deserializeBytes(order.itemData()));
            return stack == null || stack.getItem() == null ? null : traits(stack);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    public static Kind kind(HItem item) {
        if (item.isOrbItem()) {
            return Kind.ORB;
        }
        if (isJewelry(item)) {
            return Kind.JEWELRY;
        }
        if (isWeapon(item)) {
            return Kind.WEAPON;
        }
        ItemStack stack = plain(item);
        Equippable worn = stack.get(DataComponents.EQUIPPABLE);
        if (worn != null) {
            switch (worn.slot()) {
                case HEAD -> {
                    return Kind.HEAD;
                }
                case CHEST -> {
                    return Kind.CHEST;
                }
                case LEGS -> {
                    return Kind.LEGS;
                }
                case FEET -> {
                    return Kind.FEET;
                }
                default -> {
                }
            }
        }
        return stack.has(DataComponents.TOOL) ? Kind.TOOL : Kind.OTHER;
    }

    private static boolean isWeapon(HItem item) {
        return item.getTags().stream().anyMatch(tag -> tag.equals("equipment.weapon") || tag.startsWith("weapon."));
    }

    private static boolean isJewelry(HItem item) {
        Set<String> tags = item.getTags();
        return tags.contains("accessories") || tags.contains("ring") || tags.contains("necklace");
    }

    /** Cheaper than a stack with texts and attributes. */
    private static ItemStack plain(HItem item) {
        ItemStack stack = new ItemStack(item.getBaseItem());
        stack.applyComponents(item.getPatch());
        return stack;
    }
}
