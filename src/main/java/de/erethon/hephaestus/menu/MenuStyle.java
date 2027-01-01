package de.erethon.hephaestus.menu;

import io.papermc.paper.datacomponent.DataComponentTypes;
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
 * The painted look of the 6 row menus: a window title that draws the panel over the chest, and items that
 * show icons from the resource pack. The art comes from tools/crafting_art.py and tools/menu_art.py.
 */
public final class MenuStyle {

    public static final TextColor TITLE_COLOR = TextColor.color(0xF1ECE2);
    public static final TextColor TEXT_COLOR = TextColor.color(0xC3C9C8);
    public static final TextColor GOOD_COLOR = TextColor.color(0x9CC48A);
    public static final TextColor BAD_COLOR = TextColor.color(0xE8604C);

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

    private MenuStyle() {
    }

    /** A text from the language files in the player's language. */
    public static Component message(Player player, String key, Component... arguments) {
        Locale locale = player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return GlobalTranslator.render(Component.translatable("hephaestus." + key, arguments), locale);
    }

    /**
     * @param panel  font with the tiles of the panel
     * @param marked slot that gets the red marker, or -1
     */
    public static Component title(String panel, Component text, int marked) {
        StringBuilder glyphs = new StringBuilder(PANEL);
        if (marked >= 0) {
            int x = TITLE_X + marked % 9 * SLOT_SIZE - MARKER_OVERLAP;
            // Bitmap glyphs advance one pixel past their art
            glyphs.append(move(x)).append((char) (0xE100 + marked / 9)).append(move(-x - MARKER_WIDTH - 1));
        }
        return Component.text()
                .append(Component.text(glyphs + move(TITLE_INDENT), NamedTextColor.WHITE).font(Key.key("hephaestus", panel)))
                .append(text.font(TITLE_FONT).color(TITLE_COLOR))
                .shadowColor(ShadowColor.none()).build();
    }

    /** @param model item model in the hephaestus namespace */
    public static ItemStack icon(String model, Component name, List<Component> lore) {
        ItemStack item = picture(model);
        item.unsetData(DataComponentTypes.TOOLTIP_DISPLAY);
        item.setData(DataComponentTypes.CUSTOM_NAME, plain(name.colorIfAbsent(TITLE_COLOR)));
        item.setData(DataComponentTypes.LORE, lore(lore));
        return item;
    }

    /** An item without a tooltip. */
    public static ItemStack picture(String model) {
        ItemStack item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("hephaestus", model));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return item;
    }

    public static ItemLore lore(List<Component> lines) {
        return ItemLore.lore(lines.stream().map(line -> plain(line.colorIfAbsent(TEXT_COLOR))).toList());
    }

    /** A copy of the item for a menu, with lines below its own description. */
    public static ItemStack described(ItemStack item, List<Component> lines) {
        ItemStack copy = item.clone();
        ItemLore own = copy.getData(DataComponentTypes.LORE);
        ItemLore.Builder lore = ItemLore.lore();
        if (own != null && !own.lines().isEmpty()) {
            lore.addLines(own.lines()).addLine(Component.empty());
        }
        copy.setData(DataComponentTypes.LORE, lore.addLines(lore(lines).lines()).build());
        return copy;
    }

    private static Component plain(Component text) {
        return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Gives the item to the player and drops what does not fit. */
    public static void give(Player player, ItemStack item) {
        if (player.isDead()) {
            // The inventory is cleared after the menu closes. This lies next to what the player dropped on death
            player.getWorld().dropItem(player.getLocation(), item);
            return;
        }
        if (!player.isConnected()) {
            // The inventory was already saved
            dropOwned(player, item);
            return;
        }
        player.getInventory().addItem(item).values().forEach(rest -> dropOwned(player, rest));
    }

    /** Nobody else can pick it up, so a full inventory in a crowd does not hand the item to a bystander. */
    private static void dropOwned(Player player, ItemStack item) {
        player.getWorld().dropItem(player.getLocation(), item, drop -> drop.setOwner(player.getUniqueId()));
    }

    private static String move(int pixels) {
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
