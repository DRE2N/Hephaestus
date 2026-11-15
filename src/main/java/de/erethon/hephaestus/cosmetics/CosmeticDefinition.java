package de.erethon.hephaestus.cosmetics;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Set;

record CosmeticDefinition(String id, String nameKey, Identifier model, Set<String> items, boolean free) {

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
        if (!supports(stack) || model.equals(stack.get(DataComponents.ITEM_MODEL))) {
            return stack;
        }
        ItemStack copy = stack.copy();
        copy.set(DataComponents.ITEM_MODEL, model);
        return copy;
    }
}
