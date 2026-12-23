package de.erethon.hephaestus.accessories;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The window with the jewellery slots. It only shows what {@link Accessories} has stored: every click
 * is handled there, so items never live in this inventory.
 */
final class AccessoryMenu implements InventoryHolder {

    static final int SIZE = 27;

    // Glyphs from tools/accessory_art.py
    private static final Key PANEL_FONT = Key.key("hephaestus", "accessories");
    private static final Key TITLE_FONT = Key.key("hephaestus", "accessories_title");
    private static final String TO_WINDOW_EDGE = "\uf801";
    private static final String BACK_ONE = "\uf802";
    private static final String BACK_TO_LEFT = "\uf803";
    private static final String TITLE_INDENT = "\uf804";
    private static final int TILE_ROWS = 3;
    private static final int TILE_COLUMNS = 4;
    private static final String PANEL = panel();
    private static final TextColor TITLE_COLOR = TextColor.color(0xF4D68C);

    static final int BACK_SLOT = 0;

    private final UUID character;
    private final Inventory inventory;

    AccessoryMenu(Player player, UUID character) {
        this.character = character;
        Component title = Component.text().append(Component.text(PANEL, NamedTextColor.WHITE).font(PANEL_FONT))
                .append(Accessories.message(player, "title").font(TITLE_FONT).color(TITLE_COLOR))
                .shadowColor(ShadowColor.none()).build();
        this.inventory = Bukkit.createInventory(this, SIZE, title);
    }

    private static ItemStack backButton(Player player) {
        ItemStack icon = ItemStack.of(Material.PAPER);
        icon.setData(DataComponentTypes.ITEM_MODEL, Key.key("hephaestus", "accessory/back"));
        icon.setData(DataComponentTypes.CUSTOM_NAME, Accessories.message(player, "back")
                .color(TITLE_COLOR).decoration(TextDecoration.ITALIC, false));
        return icon;
    }

    void show(Player player, Map<AccessorySlot, ItemStack> worn) {
        inventory.setItem(BACK_SLOT, backButton(player));
        for (AccessorySlot slot : AccessorySlot.values()) {
            ItemStack item = worn.get(slot);
            inventory.setItem(slot.menuSlot(), item == null ? emptySlot(player, slot) : item.clone());
        }
    }

    UUID character() {
        return character;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    private static ItemStack emptySlot(Player player, AccessorySlot slot) {
        ItemStack icon = ItemStack.of(Material.PAPER);
        icon.setData(DataComponentTypes.ITEM_MODEL, Key.key("hephaestus", "accessory/" + slot.tag() + "_empty"));
        icon.setData(DataComponentTypes.CUSTOM_NAME, Accessories.message(player, "slot." + slot.tag())
                .color(TITLE_COLOR).decoration(TextDecoration.ITALIC, false));
        icon.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(Accessories.message(player, "slot.empty")
                .color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false))));
        return icon;
    }

    private static String panel() {
        StringBuilder glyphs = new StringBuilder(TO_WINDOW_EDGE);
        for (int row = 0; row < TILE_ROWS; row++) {
            for (int column = 0; column < TILE_COLUMNS; column++) {
                // Every tile advances one pixel past its art
                glyphs.append((char) (0xE000 + row * TILE_COLUMNS + column)).append(BACK_ONE);
            }
            glyphs.append(BACK_TO_LEFT);
        }
        return glyphs.append(TITLE_INDENT).toString();
    }
}
