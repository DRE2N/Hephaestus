package de.erethon.hephaestus.tooltip;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemTooltipTest {

    @Test
    void wrapsTextWithinTheLimitWithoutLosingWords() {
        String text = "Orb des Wächters, welche schützende Heilung und standhafte Verteidigung verleiht.";
        List<String> lines = TooltipFont.BODY.wrap(text, 170);
        assertTrue(lines.size() > 1);
        assertTrue(lines.stream().allMatch(line -> TooltipFont.BODY.width(line) <= 170));
        assertEquals(text, String.join(" ", lines));
    }

    @Test
    void keepsWordsThatAreWiderThanTheLimit() {
        assertEquals(List.of("a", "Donaudampfschifffahrt", "b"), TooltipFont.BODY.wrap("a Donaudampfschifffahrt b", 20));
    }

    @Test
    void unwrapFindsTheOriginalText() {
        Component name = Component.translatable("item.minecraft.stone", NamedTextColor.RED);
        assertEquals(name, ItemTooltip.unwrap(ItemTooltip.wrap(name, TooltipFont.TITLE, null), TooltipFont.TITLE));
        assertEquals(name, ItemTooltip.unwrap(name, TooltipFont.TITLE));
    }

    @Test
    void leavesOutEmptySections() {
        assertTrue(ItemTooltip.layout(List.of(), List.of(List.of(), List.of()), "", NamedTextColor.WHITE).isEmpty());
    }

    @Test
    void writesNumbersInTheLanguageOfTheViewer() {
        assertEquals("+2,5", ItemTooltip.signed(2.5, Locale.GERMANY));
        assertEquals("–3", ItemTooltip.signed(-3, Locale.US));
    }
}
