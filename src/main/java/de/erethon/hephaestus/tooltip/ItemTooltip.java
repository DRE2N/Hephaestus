package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.supplies.ItemBonus;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.items.orbs.OrbColor;
import de.erethon.hephaestus.items.orbs.OrbSocket;
import de.erethon.hephaestus.menu.MenuStyle;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The painted tooltip of an item: a sheet of ink with a brush stroke in the color of its rarity, and a
 * laid out description.
 * Only the copy that is sent to a player looks like this. The stored item keeps its plain name and lore for
 * players without the resource pack, and because the layout depends on the language of the viewer.
 */
public final class ItemTooltip {

    private static final String STYLE_PREFIX = "item_";
    private static final String PLAIN_SUFFIX = "_plain";
    private static final Key ICONS = Key.key("hephaestus", "item_icons");
    private static final String SOCKET_FULL = "\ue000";
    private static final String SOCKET_EMPTY = "\ue001";
    private static final String DIVIDER = "\ue002";
    private static final int SOCKET_WIDTH = 9;
    private static final int ICON_GAP = 3;
    private static final int COLUMN_GAP = 5;
    private static final int TEXT_WIDTH = 170;

    private static final TextColor QUIET = TextColor.color(0x8E9799);
    private static final TextColor FLAVOUR = TextColor.color(0xA9A08E);

    private ItemTooltip() {
    }

    /** One value in a list of stats. The icon is only set on the first value of a socket. */
    record Stat(String icon, TextColor iconColor, String value, boolean negative, String label) {
    }

    /** Returns a painted copy, or the same stack if it has no tooltip or brings its own background. */
    static ItemStack paint(ItemStack stack, Locale locale) {
        if (stack.isEmpty() || stack.has(DataComponents.TOOLTIP_STYLE)
                || stack.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT).hideTooltip()) {
            return stack;
        }
        HItem item = customItem(stack);
        return TooltipCache.get(item, stack, locale, () -> draw(item, stack, locale)).applyTo(stack);
    }

    /** Only depends on what is part of the key in {@link TooltipCache}, and on what makes it invalid. */
    static TooltipCache.Look draw(HItem item, ItemStack stack, Locale locale) {
        HItemStack data = item == null ? null : HItemStack.read(item, stack);
        HRarity rarity = data == null ? HRarity.COMMON : data.getRarity();
        // Names of ordinary items keep the color that the client gives them
        TextColor nameColor = data == null ? null : MenuStyle.TITLE_COLOR;
        net.minecraft.network.chat.Component itemName = paintName(stack.get(DataComponents.ITEM_NAME), nameColor);
        net.minecraft.network.chat.Component customName = paintName(stack.get(DataComponents.CUSTOM_NAME), nameColor);

        List<Component> lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                .map(PaperAdventure::asAdventure).toList();
        List<Component> lines = new ArrayList<>();
        int own = data == null ? 0 : ownLines(lore, data);
        if (own >= 0 && data != null) {
            lines.addAll(describe(data, locale));
            List<Component> added = lore.subList(own, lore.size());
            // Menus put an empty line between the description and their own lines
            while (!added.isEmpty() && isBlank(added.getFirst())) {
                added = added.subList(1, added.size());
            }
            if (!added.isEmpty()) {
                lines.add(divider(rarity.getTooltipColor()));
                added.forEach(line -> lines.add(wrap(line, TooltipFont.BODY, MenuStyle.TEXT_COLOR)));
            }
        } else {
            lore.forEach(line -> lines.add(wrap(line, TooltipFont.BODY, MenuStyle.TEXT_COLOR)));
        }
        ItemLore paintedLore = lines.isEmpty() && lore.isEmpty() ? null
                : new ItemLore(lines.stream().limit(ItemLore.MAX_LINES).map(PaperAdventure::asVanilla).toList());
        String look = STYLE_PREFIX + rarity.name().toLowerCase(Locale.ROOT) + (lines.isEmpty() ? PLAIN_SUFFIX : "");
        return new TooltipCache.Look(itemName, customName, paintedLore, Identifier.fromNamespaceAndPath("hephaestus", look));
    }

    /** Turns a painted copy back into the plain item. Clients in creative mode send their copies to the server. */
    static ItemStack restore(ItemStack stack) {
        Identifier style = stack.get(DataComponents.TOOLTIP_STYLE);
        if (style == null || !style.getNamespace().equals("hephaestus") || !style.getPath().startsWith(STYLE_PREFIX)) {
            return stack;
        }
        ItemStack plain = stack.copy();
        plain.remove(DataComponents.TOOLTIP_STYLE);
        restoreName(plain, DataComponents.ITEM_NAME);
        restoreName(plain, DataComponents.CUSTOM_NAME);
        HItem item = customItem(plain);
        if (item != null) {
            HItemStack data = HItemStack.read(item, plain);
            data.updateVisuals();
            return data.getVanillaStack();
        }
        ItemLore lore = plain.get(DataComponents.LORE);
        if (lore != null) {
            plain.set(DataComponents.LORE, new ItemLore(lore.lines().stream()
                    .map(line -> PaperAdventure.asVanilla(unwrap(PaperAdventure.asAdventure(line), TooltipFont.BODY))).toList()));
        }
        return plain;
    }

    private static HItem customItem(ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) {
            return null;
        }
        CompoundTag tag = custom.getUnsafe();
        Identifier key = tag.getString("hephaestus-id").map(Identifier::tryParse).orElse(null);
        HItem item = key == null ? null : Hephaestus.INSTANCE.getLibrary().get(key);
        return item == null || item.isVanilla() ? null : item;
    }

    private static net.minecraft.network.chat.Component paintName(net.minecraft.network.chat.Component name, TextColor color) {
        return name == null ? null : PaperAdventure.asVanilla(wrap(PaperAdventure.asAdventure(name), TooltipFont.TITLE, color));
    }

    private static void restoreName(ItemStack stack, DataComponentType<net.minecraft.network.chat.Component> type) {
        net.minecraft.network.chat.Component name = stack.get(type);
        if (name != null) {
            stack.set(type, PaperAdventure.asVanilla(unwrap(PaperAdventure.asAdventure(name), TooltipFont.TITLE)));
        }
    }

    /** Puts the text into a component that only carries the style, so that unwrap can find the original again. */
    static Component wrap(Component text, TooltipFont font, TextColor color) {
        return Component.empty().font(font.key()).color(color).decoration(TextDecoration.ITALIC, false).append(text);
    }

    static Component unwrap(Component text, TooltipFont font) {
        boolean wrapped = text instanceof TextComponent holder && holder.content().isEmpty()
                && font.key().equals(text.font()) && text.children().size() == 1;
        return wrapped ? text.children().getFirst() : text;
    }

    /** How many of the lines are the item's own description, or -1 if something else replaced it. */
    private static int ownLines(List<Component> lore, HItemStack data) {
        List<net.minecraft.network.chat.Component> plain = data.plainLore();
        if (lore.size() < plain.size()) {
            return -1;
        }
        for (int index = 0; index < plain.size(); index++) {
            if (!text(lore.get(index)).equals(text(PaperAdventure.asAdventure(plain.get(index))))) {
                return -1;
            }
        }
        return plain.size();
    }

    private static List<Component> describe(HItemStack data, Locale locale) {
        HItem item = data.getItem();
        HRarity rarity = data.getRarity();
        String id = "hephaestus.item." + item.getKey().toString().replace(":", ".");
        List<Component> heading = new ArrayList<>();
        boolean graded = data.getItemLevel() != 0 || rarity != HRarity.COMMON;
        if (graded) {
            heading.add(caps(translate(rarity.getTranslationKey(), locale), rarity.getTooltipColor(), locale));
        }
        String category = translate(id + ".category", locale);
        if (!category.isBlank()) {
            heading.add(caps(category, MenuStyle.TEXT_COLOR, locale));
        }
        if (data.getItemLevel() != 0) {
            heading.add(caps(render(Component.translatable("hephaestus.tooltip.level", Component.text(data.getItemLevel())), locale), QUIET, locale));
        }
        if (data.getReinforcement() > 0) {
            heading.add(caps(render(Component.translatable("hephaestus.tooltip.reinforced", Component.text(data.getReinforcement())), locale), MenuStyle.GOOD_COLOR, locale));
        }
        String flavour = translate(id + ".flavour", locale);
        if (!data.getPlayerAddedFlavourText().isEmpty()) {
            flavour += " " + text(MiniMessage.miniMessage().deserialize(data.getPlayerAddedFlavourText()));
        }
        List<List<Stat>> groups = item.isOrbItem() ? List.of(orbStats(data, locale)) : List.of(bonusStats(item, locale), baseStats(data, locale), socketStats(data, locale));
        return layout(heading, groups, flavour.strip(), rarity.getTooltipColor());
    }

    static List<Component> layout(List<Component> heading, List<List<Stat>> groups, String flavour, TextColor accent) {
        List<Component> lines = new ArrayList<>();
        if (!heading.isEmpty()) {
            Component line = Component.empty();
            for (int index = 0; index < heading.size(); index++) {
                line = index == 0 ? line : line.append(styled("  •  ", TooltipFont.CAPS, QUIET));
                line = line.append(heading.get(index));
            }
            lines.add(line);
        }
        for (List<Stat> group : groups) {
            if (!group.isEmpty()) {
                lines.add(divider(accent));
                lines.addAll(columns(group));
            }
        }
        if (!flavour.isEmpty()) {
            lines.add(divider(accent));
            TooltipFont.BODY.wrap(flavour, TEXT_WIDTH).forEach(line -> lines.add(styled(line, TooltipFont.BODY, FLAVOUR)));
        }
        return lines;
    }

    /** Values end on one edge and labels start on another. */
    private static List<Component> columns(List<Stat> stats) {
        boolean icons = stats.stream().anyMatch(stat -> stat.icon() != null);
        double column = stats.stream().filter(stat -> stat.value() != null)
                .mapToDouble(stat -> TooltipFont.BODY.width(stat.value())).max().orElse(0);
        List<Component> lines = new ArrayList<>();
        for (Stat stat : stats) {
            Component line = Component.empty().decoration(TextDecoration.ITALIC, false);
            if (icons) {
                line = line.append(stat.icon() == null ? space(SOCKET_WIDTH)
                        : icon(stat.icon(), stat.iconColor())).append(space(ICON_GAP));
            }
            if (stat.value() == null) {
                line = line.append(styled(stat.label(), TooltipFont.BODY, QUIET));
            } else {
                line = line.append(space((int) Math.round(column - TooltipFont.BODY.width(stat.value()))))
                        .append(styled(stat.value(), TooltipFont.BODY, stat.negative() ? MenuStyle.BAD_COLOR : MenuStyle.GOOD_COLOR))
                        .append(space(COLUMN_GAP))
                        .append(styled(stat.label(), TooltipFont.BODY, MenuStyle.TEXT_COLOR));
            }
            lines.add(line);
        }
        return lines;
    }

    private static List<Stat> bonusStats(HItem item, Locale locale) {
        ItemBonus bonus = item.getBonus();
        if (bonus == null) {
            return List.of();
        }
        List<Stat> stats = new ArrayList<>();
        stats.add(new Stat(null, null, null, false, render(Component.translatable("hephaestus.supplies.kind." + bonus.kind().key(),
                Component.text(bonus.minutes())), locale)));
        bonus.attributes().forEach((key, value) -> stats.add(stat(null, null, key, value, locale)));
        return stats;
    }

    private static List<Stat> baseStats(HItemStack data, Locale locale) {
        Map<String, Double> values = data.getBaseAttributes();
        return new TreeSet<>(values.keySet()).stream()
                .map(key -> stat(null, null, key, values.get(key), locale)).toList();
    }

    private static List<Stat> socketStats(HItemStack data, Locale locale) {
        List<Stat> stats = new ArrayList<>();
        for (OrbSocket socket : data.getSockets()) {
            TextColor color = color(socket.getColor());
            if (socket.isEmpty()) {
                stats.add(new Stat(SOCKET_EMPTY, color, null, false, render(Component.translatable(
                        "hephaestus.upgrade.orb.empty_socket", socket.getColor().displayComponent()), locale)));
                continue;
            }
            CompoundTag values = socket.getInserted().getValues();
            String icon = SOCKET_FULL;
            for (String key : new TreeSet<>(values.keySet())) {
                stats.add(stat(icon, color, key, values.getDoubleOr(key, 0), locale));
                icon = null;
            }
            if (icon != null) {
                stats.add(new Stat(icon, color, null, false, render(socket.getColor().displayComponent(), locale)));
            }
        }
        if (data.hasSockets() && data.getOrbLimit() > data.getItemLevel()) {
            stats.add(note("orb_limit", data.getOrbLimit(), locale));
        }
        if (data.hasSockets() && data.getRequiredLevel() > data.getItemLevel()) {
            stats.add(note("required_level", data.getRequiredLevel(), locale));
        }
        return stats;
    }

    private static Stat note(String key, int level, Locale locale) {
        return new Stat(null, null, null, false, render(Component.translatable("hephaestus.tooltip." + key, Component.text(level)), locale));
    }

    private static List<Stat> orbStats(HItemStack data, Locale locale) {
        List<Stat> stats = new ArrayList<>();
        OrbColor orb = data.getItem().getOrbColor();
        stats.add(new Stat(SOCKET_FULL, color(orb), null, false, render(orb.displayComponent(), locale)));
        Map<String, double[]> ranges = data.getGrantedRanges();
        if (ranges != null) {
            for (String key : new TreeSet<>(ranges.keySet())) {
                double low = ranges.get(key)[0];
                double high = ranges.get(key)[1];
                String value = low == high ? signed(low, locale)
                        : signed(low, locale) + (low < 0 ? " … " : "–") + (low < 0 ? signed(high, locale) : number(high, locale));
                stats.add(new Stat(null, null, value, high <= 0, translate(HItemStack.getAttributeTranslationKey(key), locale)));
            }
        }
        return stats;
    }

    private static Stat stat(String icon, TextColor color, String key, double value, Locale locale) {
        String shown = key.equals(HItemStack.WEAPON_STRENGTH) ? number(value, locale) : signed(value, locale);
        return new Stat(icon, color, shown, value < 0, translate(HItemStack.getAttributeTranslationKey(key), locale));
    }

    static String signed(double value, Locale locale) {
        return (value < 0 ? "–" : "+") + number(Math.abs(value), locale);
    }

    private static String number(double value, Locale locale) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(locale)).format(value);
    }

    private static TextColor color(OrbColor orb) {
        return switch (orb) {
            case RED -> TextColor.color(0xE8604C);
            case BLUE -> TextColor.color(0x6FA8E8);
            case GREEN -> TextColor.color(0x8CC47A);
            case PRISMATIC -> TextColor.color(0xD79BEA);
        };
    }

    static Component caps(String text, TextColor color, Locale locale) {
        return styled(text.toUpperCase(locale), TooltipFont.CAPS, color);
    }

    private static Component styled(String text, TooltipFont font, TextColor color) {
        return Component.text(text, color).font(font.key()).decoration(TextDecoration.ITALIC, false);
    }

    private static Component divider(TextColor color) {
        return icon(DIVIDER, color);
    }

    private static Component icon(String glyph, TextColor color) {
        return Component.text(glyph, color).font(ICONS).decoration(TextDecoration.ITALIC, false).shadowColor(ShadowColor.none());
    }

    private static Component space(int pixels) {
        StringBuilder glyphs = new StringBuilder();
        for (int bit = 0; bit < 8; bit++) {
            if ((pixels & 1 << bit) != 0) {
                glyphs.append((char) (0xFA00 + (1 << bit)));
            }
        }
        return Component.text(glyphs.toString()).font(ICONS);
    }

    private static boolean isBlank(Component line) {
        return text(line).isBlank();
    }

    private static String translate(String key, Locale locale) {
        return Hephaestus.INSTANCE.getTranslationManager().getTranslationRegistry().contains(key)
                ? render(Component.translatable(key), locale) : "";
    }

    private static String render(Component text, Locale locale) {
        return text(GlobalTranslator.render(text, locale));
    }

    private static String text(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
