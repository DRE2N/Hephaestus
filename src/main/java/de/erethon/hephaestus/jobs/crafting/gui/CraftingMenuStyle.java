package de.erethon.hephaestus.jobs.crafting.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * The painted look of the crafting station and the recipe discovery menu: window titles that draw the
 * panel, and items that show icons from the resource pack. The art comes from tools/crafting_art.py.
 */
final class CraftingMenuStyle {

    /** Frames of the hammer: a full swing, the frame that hits the anvil, and the burst at the end. */
    static final int SWING_FRAMES = 8;
    static final int HIT_FRAME = 5;
    static final int FINISH_FRAMES = 7;
    static final int HEAT_STEPS = 24;

    static final TextColor TITLE_COLOR = TextColor.color(0xF1ECE2);
    static final TextColor TEXT_COLOR = TextColor.color(0xC3C9C8);
    static final TextColor GOOD_COLOR = TextColor.color(0x9CC48A);
    static final TextColor BAD_COLOR = TextColor.color(0xE8604C);

    private static final Key STATION_FONT = Key.key("hephaestus", "crafting_station");
    private static final Key DISCOVERY_FONT = Key.key("hephaestus", "recipe_discovery");
    private static final Key TITLE_FONT = Key.key("hephaestus", "accessories_title");
    private static final int WIDTH = 176;
    private static final int TILE_ROWS = 6;
    private static final int TILE_COLUMNS = 4;
    private static final int TITLE_X = 8;
    private static final int TITLE_INDENT = 11;
    private static final int MARKER_WIDTH = 22;
    private static final int MARKER_OVERLAP = 3;
    private static final int SLOT_SIZE = 18;
    private static final String PANEL = panel();

    private CraftingMenuStyle() {
    }

    static Component message(Player player, String key, Component... arguments) {
        Locale locale = player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return GlobalTranslator.render(Component.translatable("hephaestus.crafting." + key, arguments), locale);
    }

    /**
     * @param selectedSlot the slot of the chosen recipe, or -1
     */
    static Component stationTitle(Component text, int selectedSlot) {
        StringBuilder glyphs = new StringBuilder(PANEL);
        if (selectedSlot >= 0) {
            int x = TITLE_X + selectedSlot % 9 * SLOT_SIZE - MARKER_OVERLAP;
            // Bitmap glyphs advance one pixel past their art
            glyphs.append(move(x)).append((char) (0xE100 + selectedSlot / 9)).append(move(-x - MARKER_WIDTH - 1));
        }
        return title(glyphs.toString(), STATION_FONT, text);
    }

    static Component discoveryTitle(Component text) {
        return title(PANEL, DISCOVERY_FONT, text);
    }

    private static Component title(String glyphs, Key font, Component text) {
        return Component.text()
                .append(Component.text(glyphs + move(TITLE_INDENT), NamedTextColor.WHITE).font(font))
                .append(text.font(TITLE_FONT).color(TITLE_COLOR))
                .shadowColor(ShadowColor.none()).build();
    }

    static ItemStack icon(String icon, Component name, List<Component> lore) {
        ItemStack item = picture(icon);
        item.unsetData(DataComponentTypes.TOOLTIP_DISPLAY);
        item.setData(DataComponentTypes.CUSTOM_NAME, plain(name.colorIfAbsent(TITLE_COLOR)));
        item.setData(DataComponentTypes.LORE, lore(lore));
        return item;
    }

    static ItemStack icon(String icon, Component name, Component... lore) {
        return icon(icon, name, List.of(lore));
    }

    /** An item without a tooltip. */
    static ItemStack picture(String icon) {
        ItemStack item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("hephaestus", "crafting/" + icon));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return item;
    }

    static ItemStack withFrame(ItemStack item, int frame) {
        item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addFloat(frame).build());
        return item;
    }

    static ItemLore lore(List<Component> lines) {
        return ItemLore.lore(lines.stream().map(line -> plain(line.colorIfAbsent(TEXT_COLOR))).toList());
    }

    private static Component plain(Component text) {
        return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Gives the item to the player and drops what does not fit. */
    static void give(Player player, ItemStack item) {
        if (player.isDead()) {
            // The inventory is cleared after the menu closes
            player.getWorld().dropItem(player.getLocation(), item);
            return;
        }
        player.getInventory().addItem(item).values()
                .forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest));
    }

    static String move(int pixels) {
        StringBuilder glyphs = new StringBuilder();
        int base = pixels < 0 ? 0xF900 : 0xFA00;
        int distance = Math.abs(pixels);
        for (int bit = 0; bit < 8; bit++) {
            if ((distance & 1 << bit) != 0) {
                glyphs.append((char) (base + (1 << bit)));
            }
        }
        return glyphs.toString();
    }

    private static String panel() {
        StringBuilder glyphs = new StringBuilder(move(-TITLE_X));
        for (int row = 0; row < TILE_ROWS; row++) {
            for (int column = 0; column < TILE_COLUMNS; column++) {
                glyphs.append((char) (0xE000 + row * TILE_COLUMNS + column)).append(move(-1));
            }
            glyphs.append(move(-WIDTH));
        }
        return glyphs.toString();
    }
}
