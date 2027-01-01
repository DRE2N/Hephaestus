package de.erethon.hephaestus.cosmetics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * @param model     null for titles
 * @param price     herone, 0 if it is not for sale
 * @param marks     chronicle marks, 0 if the chronicle does not have it
 * @param originKey text that says where it comes from, or null
 * @param color     of a title, or null
 */
record CosmeticDefinition(String id, CosmeticWardrobe.Type type, String nameKey, @Nullable Identifier model, Set<String> items, boolean free,
                          long price, int marks, @Nullable String originKey, @Nullable TextColor color) {

    Component name() {
        return Component.translatable(nameKey).color(color);
    }

    boolean supports(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String itemId = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .getUnsafe().getString("hephaestus-id")
                .orElseGet(() -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        return items.contains(itemId);
    }

    ItemStack render(ItemStack stack) {
        if (model == null || !supports(stack) || model.equals(stack.get(DataComponents.ITEM_MODEL))) {
            return stack;
        }
        ItemStack copy = stack.copy();
        copy.set(DataComponents.ITEM_MODEL, model);
        return copy;
    }
}
