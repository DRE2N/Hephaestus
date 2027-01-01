package de.erethon.hephaestus.crafting;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.items.Materials;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.CraftingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmokingRecipe;

import java.util.ArrayList;
import java.util.List;

/** Makes vanilla recipes give our version of a material, like our iron ingot from a furnace or an iron block. */
public final class OwnResults {

    private OwnResults() {
    }

    public static void replace() {
        List<Recipe> changed = new ArrayList<>();
        Bukkit.recipeIterator().forEachRemaining(recipe -> {
            ItemStack result = ours(recipe.getResult());
            Recipe copy = result == null ? null : withResult(recipe, result);
            if (copy != null) {
                changed.add(copy);
            }
        });
        if (!changed.isEmpty()) {
            Bukkit.removeRecipes(changed.stream().map(recipe -> ((Keyed) recipe).getKey()).toList());
            Bukkit.addRecipes(changed);
        }
    }

    private static ItemStack ours(ItemStack result) {
        HItem item = result == null || result.isEmpty() ? null : Hephaestus.getItem(result);
        if (item == null || item.getKey().toString().equals(Materials.ours(item.getKey().toString()))) {
            return null;
        }
        return HItemUtil.createItemStack(item.getKey().toString(), result.getAmount());
    }

    private static Recipe withResult(Recipe recipe, ItemStack result) {
        return switch (recipe) {
            case FurnaceRecipe old -> like(old, new FurnaceRecipe(old.getKey(), result, old.getInputChoice(), old.getExperience(), old.getCookingTime()));
            case BlastingRecipe old -> like(old, new BlastingRecipe(old.getKey(), result, old.getInputChoice(), old.getExperience(), old.getCookingTime()));
            case SmokingRecipe old -> like(old, new SmokingRecipe(old.getKey(), result, old.getInputChoice(), old.getExperience(), old.getCookingTime()));
            case CampfireRecipe old -> like(old, new CampfireRecipe(old.getKey(), result, old.getInputChoice(), old.getExperience(), old.getCookingTime()));
            case ShapedRecipe old -> {
                ShapedRecipe copy = new ShapedRecipe(old.getKey(), result).shape(old.getShape());
                old.getChoiceMap().forEach((key, choice) -> {
                    if (choice != null) {
                        copy.setIngredient(key, choice);
                    }
                });
                yield like(old, copy);
            }
            case ShapelessRecipe old -> {
                ShapelessRecipe copy = new ShapelessRecipe(old.getKey(), result);
                old.getChoiceList().forEach(copy::addIngredient);
                yield like(old, copy);
            }
            default -> null;
        };
    }

    private static Recipe like(CookingRecipe<?> old, CookingRecipe<?> copy) {
        copy.setGroup(old.getGroup());
        copy.setCategory(old.getCategory());
        return copy;
    }

    private static Recipe like(CraftingRecipe old, CraftingRecipe copy) {
        copy.setGroup(old.getGroup());
        copy.setCategory(old.getCategory());
        return copy;
    }
}
