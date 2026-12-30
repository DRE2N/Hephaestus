package de.erethon.hephaestus.tooltip;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import de.erethon.hephaestus.items.HItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Painted tooltips. The same items go out again and again: a weapon with every hit it takes, whole inventories with
 * every window. Safe to use from all network threads.
 */
public final class TooltipCache {

    private static final int MOST = 2048;

    private static final Cache<Key, Look> LOOKS = CacheBuilder.newBuilder().maximumSize(MOST)
            .expireAfterAccess(Duration.ofMinutes(10)).build();
    private static final AtomicInteger GENERATION = new AtomicInteger();

    private TooltipCache() {
    }

    /** What painting changes on a stack. Null leaves the component as it is. */
    record Look(Component itemName, Component customName, ItemLore lore, Identifier style) {

        ItemStack applyTo(ItemStack stack) {
            ItemStack painted = stack.copy();
            if (itemName != null) {
                painted.set(DataComponents.ITEM_NAME, itemName);
            }
            if (customName != null) {
                painted.set(DataComponents.CUSTOM_NAME, customName);
            }
            if (lore != null) {
                painted.set(DataComponents.LORE, lore);
            }
            painted.set(DataComponents.TOOLTIP_STYLE, style);
            return painted;
        }
    }

    /** Everything a tooltip is made of. Amount and damage are not part of it. */
    private record Key(int generation, HItem item, Component itemName, Component customName, ItemLore lore, CompoundTag data, Locale locale) {

        private Key withOwnData() {
            return new Key(generation, item, itemName, customName, lore, data == null ? null : data.copy(), locale);
        }
    }

    /**
     * Call this after items, upgrades, refining rules or translations have changed, once the new ones are in place.
     * A tooltip that is being painted from the old ones is then not used again.
     */
    public static void invalidate() {
        GENERATION.incrementAndGet();
    }

    /** @param item the custom item, or null if the tooltip only consists of the name and lore on the stack */
    static Look get(HItem item, ItemStack stack, Locale locale, Supplier<Look> paint) {
        CustomData custom = item == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        Key key = new Key(GENERATION.get(), item, stack.get(DataComponents.ITEM_NAME), stack.get(DataComponents.CUSTOM_NAME),
                stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY), custom == null ? null : custom.getUnsafe(), item == null ? null : locale);
        Look look = LOOKS.getIfPresent(key);
        if (look == null) {
            // Copied before painting, as items write into their data
            Key kept = key.withOwnData();
            look = paint.get();
            LOOKS.put(kept, look);
        }
        return look;
    }
}
