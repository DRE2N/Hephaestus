package de.erethon.hephaestus.items;

import net.minecraft.world.item.ItemStack;

/**
 * How used a piece of gear is. Gear never breaks: one point before that it is worn out, stays where it is and gives no
 * stats until it is repaired.
 */
public final class Wear {

    private Wear() {
    }

    /** Whether the item follows these rules. Tools and vanilla items break as usual. */
    public static boolean isGear(HItem item) {
        return item != null && !item.isVanilla() && item.getTags().stream().anyMatch(tag -> tag.startsWith("equipment."));
    }

    public static boolean isWornOut(ItemStack stack) {
        return stack.isDamageableItem() && stack.getDamageValue() >= most(stack.getMaxDamage());
    }

    /** The highest damage that gear can take. */
    public static int most(int maxDamage) {
        return Math.max(0, maxDamage - 1);
    }

    /** From 0 for new to 1 for worn out. */
    public static double share(ItemStack stack) {
        return stack.isDamageableItem() ? share(stack.getDamageValue(), stack.getMaxDamage()) : 0;
    }

    static double share(int damage, int maxDamage) {
        return most(maxDamage) == 0 ? 0 : Math.clamp((double) damage / most(maxDamage), 0, 1);
    }

    /** The damage after the durability of the item changed, so it stays as worn as it was. */
    static int scale(int damage, int oldMost, int newMost) {
        if (oldMost == newMost || oldMost <= 0) {
            return Math.min(damage, newMost);
        }
        return Math.clamp(Math.round((double) damage * newMost / oldMost), 0, most(newMost));
    }

    /**
     * The damage of one hit, so that new gear lasts for a number of them.
     *
     * @param random from 0 to 1, decides about the part of a point
     */
    public static int perHit(int maxDamage, int hits, double random) {
        double damage = (double) most(maxDamage) / Math.max(1, hits);
        int whole = (int) damage;
        return random < damage - whole ? whole + 1 : whole;
    }
}
