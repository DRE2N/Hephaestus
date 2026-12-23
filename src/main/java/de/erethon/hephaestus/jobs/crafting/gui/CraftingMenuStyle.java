package de.erethon.hephaestus.jobs.crafting.gui;

import de.erethon.hephaestus.menu.MenuStyle;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * The look of the crafting station and the recipe discovery menu. The art comes from tools/crafting_art.py.
 */
final class CraftingMenuStyle {

    /** Frames of the hammer: a full swing, the frame that hits the anvil, and the burst at the end. */
    static final int SWING_FRAMES = 8;
    static final int HIT_FRAME = 5;
    static final int FINISH_FRAMES = 7;
    static final int HEAT_STEPS = 24;

    static final TextColor TITLE_COLOR = MenuStyle.TITLE_COLOR;
    static final TextColor TEXT_COLOR = MenuStyle.TEXT_COLOR;
    static final TextColor GOOD_COLOR = MenuStyle.GOOD_COLOR;
    static final TextColor BAD_COLOR = MenuStyle.BAD_COLOR;

    private CraftingMenuStyle() {
    }

    static Component message(Player player, String key, Component... arguments) {
        return MenuStyle.message(player, "crafting." + key, arguments);
    }

    /**
     * @param selectedSlot the slot of the chosen recipe, or -1
     */
    static Component stationTitle(Component text, int selectedSlot) {
        return MenuStyle.title("crafting_station", text, selectedSlot);
    }

    static Component discoveryTitle(Component text) {
        return MenuStyle.title("recipe_discovery", text, -1);
    }

    static ItemStack icon(String icon, Component name, List<Component> lore) {
        return MenuStyle.icon("crafting/" + icon, name, lore);
    }

    static ItemStack icon(String icon, Component name, Component... lore) {
        return icon(icon, name, List.of(lore));
    }

    /** An item without a tooltip. */
    static ItemStack picture(String icon) {
        return MenuStyle.picture("crafting/" + icon);
    }

    static ItemStack withFrame(ItemStack item, int frame) {
        item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addFloat(frame).build());
        return item;
    }

    static ItemLore lore(List<Component> lines) {
        return MenuStyle.lore(lines);
    }

    static void give(Player player, ItemStack item) {
        MenuStyle.give(player, item);
    }
}
