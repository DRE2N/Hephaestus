package de.erethon.hephaestus.accessories;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItemStack;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Set;

/** A place where a character wears jewellery. Items fit by their tag. The menu slots match the painted panel. */
public enum AccessorySlot {
    NECKLACE("necklace", 13),
    RING_LEFT("ring", 10),
    RING_RIGHT("ring", 16);

    private final String tag;
    private final int menuSlot;

    AccessorySlot(String tag, int menuSlot) {
        this.tag = tag;
        this.menuSlot = menuSlot;
    }

    /** The item tag that fits here, also used for the texts and the empty slot's icon. */
    public String tag() {
        return tag;
    }

    int menuSlot() {
        return menuSlot;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean accepts(ItemStack stack) {
        return tags(stack).contains(tag);
    }

    static AccessorySlot atMenuSlot(int menuSlot) {
        for (AccessorySlot slot : values()) {
            if (slot.menuSlot == menuSlot) {
                return slot;
            }
        }
        return null;
    }

    public static boolean isAccessory(ItemStack stack) {
        Set<String> tags = tags(stack);
        for (AccessorySlot slot : values()) {
            if (tags.contains(slot.tag)) {
                return true;
            }
        }
        return false;
    }

    static Set<String> tags(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Set.of();
        }
        HItemStack item = Hephaestus.getStack(stack);
        if (item == null || item.getItem() == null || item.getItem().getTags() == null) {
            return Set.of();
        }
        return item.getItem().getTags();
    }
}
