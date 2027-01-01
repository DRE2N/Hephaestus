package de.erethon.hephaestus.utils;

import de.erethon.hephaestus.items.HItemUtil;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Counts and takes materials in the inventory of a player. */
public final class Carried {

    private Carried() {
    }

    public static int count(Player player, String id) {
        int count = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && HItemUtil.matchesItemId(id, item)) {
                count += item.getAmount();
            }
        }
        return count;
    }

    /** @return false if there are too few, then nothing is taken */
    public static boolean take(Player player, String id, int amount) {
        if (count(player, id) < amount) {
            return false;
        }
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length && amount > 0; slot++) {
            if (contents[slot] == null || !HItemUtil.matchesItemId(id, contents[slot])) {
                continue;
            }
            int taken = Math.min(amount, contents[slot].getAmount());
            amount -= taken;
            ItemStack left = contents[slot].clone();
            left.setAmount(left.getAmount() - taken);
            player.getInventory().setItem(slot, left.getAmount() == 0 ? null : left);
        }
        return true;
    }
}
