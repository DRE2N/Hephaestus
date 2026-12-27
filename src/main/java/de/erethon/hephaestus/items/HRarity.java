package de.erethon.hephaestus.items;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

public enum HRarity {
    TRASH(NamedTextColor.DARK_GRAY, 0x8C8F91),
    COMMON(NamedTextColor.WHITE, 0xD9D5CB),
    UNCOMMON(NamedTextColor.GREEN, 0x8CC47A),
    RARE(NamedTextColor.BLUE, 0x6FA8E8),
    EPIC(NamedTextColor.DARK_PURPLE, 0xB583E6),
    LEGENDARY(NamedTextColor.GOLD, 0xF0B24A),
    MYTHIC(NamedTextColor.DARK_RED, 0xF0604F);

    private final TextColor color;
    private final TextColor tooltipColor;

    HRarity(TextColor color, int tooltipColor) {
        this.color = color;
        this.tooltipColor = TextColor.color(tooltipColor);
    }

    /** The text color on the painted tooltip, readable on its dark ground. */
    public TextColor getTooltipColor() {
        return tooltipColor;
    }

    public TextColor getColor() {
        return color;
    }

    public String getTranslationKey() {
        return "hephaestus.rarity." + name().toLowerCase() + ".name";
    }
}
