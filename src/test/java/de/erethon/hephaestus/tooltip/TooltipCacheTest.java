package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.supplies.ItemBonus;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tooltip from the cache has to be exactly the one that would be painted now. */
class TooltipCacheTest {

    private static final Identifier KEY = Identifier.parse("erethon:cached_sword");

    private Hephaestus plugin;
    private HItem sword;

    @BeforeEach
    void createItem() throws Exception {
        plugin = TestPlugin.create();
        sword = new HItem(KEY, Items.IRON_SWORD, DataComponentPatch.EMPTY);
        TestPlugin.items(plugin, sword);
        plugin.registerTranslation("hephaestus.item.erethon.cached_sword.category", Locale.US, "Weapon");
        plugin.registerTranslation("hephaestus.tooltip.level", Locale.US, "Level {0}");
        plugin.registerTranslation("hephaestus.tooltip.level", Locale.GERMANY, "Stufe {0}");
    }

    private ItemStack sword(int level) {
        HItemStack stack = new HItemStack(sword);
        stack.setItemLevel(level);
        stack.setRarity(HRarity.EPIC);
        stack.applySocketPattern("RG");
        stack.updateVisuals();
        return stack.getVanillaStack();
    }

    private static ItemStack fresh(ItemStack stack, Locale locale) {
        HItem item = Hephaestus.getItem(stack);
        return ItemTooltip.draw(item == null || item.isVanilla() ? null : item, stack, locale).applyTo(stack);
    }

    private static ItemStack assertCurrent(ItemStack stack, Locale locale) {
        ItemStack expected = fresh(stack, locale);
        for (int round = 0; round < 2; round++) {
            ItemStack painted = ItemTooltip.paint(stack, locale);
            assertTrue(ItemStack.matches(expected, painted), () -> expected.getComponentsPatch() + "\n" + painted.getComponentsPatch());
        }
        return expected;
    }

    @Test
    void cachedTooltipsEqualFreshOnes() {
        ItemStack renamed = sword(5);
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Biter"));
        ItemStack inMenu = sword(5);
        List<Component> lines = new ArrayList<>(inMenu.get(DataComponents.LORE).lines());
        lines.add(Component.empty());
        lines.add(Component.literal("Click to buy"));
        inMenu.set(DataComponents.LORE, new ItemLore(lines));
        ItemStack note = new ItemStack(Items.PAPER);
        note.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("A note"))));
        for (ItemStack stack : List.of(sword(5), sword(6), renamed, inMenu, note, new ItemStack(Items.STONE))) {
            for (Locale locale : List.of(Locale.US, Locale.GERMANY)) {
                assertCurrent(stack, locale);
            }
        }
        assertNotEquals(ItemTooltip.paint(sword(5), Locale.US).get(DataComponents.LORE), ItemTooltip.paint(sword(5), Locale.GERMANY).get(DataComponents.LORE));
    }

    @Test
    void wearAndAmountUseTheSameTooltip() {
        ItemStack stack = sword(5);
        ItemStack painted = assertCurrent(stack, Locale.US);
        ItemLore lore = ItemTooltip.paint(stack, Locale.US).get(DataComponents.LORE);
        stack.setDamageValue(17);
        ItemStack worn = ItemTooltip.paint(stack, Locale.US);
        assertSame(lore, worn.get(DataComponents.LORE));
        assertEquals(17, worn.getDamageValue());
        assertEquals(0, painted.getDamageValue());
        ItemStack bread = new ItemStack(Items.BREAD, 7);
        assertEquals(7, assertCurrent(bread, Locale.US).getCount());
        assertEquals(3, assertCurrent(bread.copyWithCount(3), Locale.US).getCount());
    }

    @Test
    void changingTheDataInPlaceIsNoticed() {
        ItemStack stack = sword(5);
        assertCurrent(stack, Locale.US);
        // Writes into the same data that the cached one was painted from
        new HItemStack(sword, stack).setItemLevel(9);
        assertCurrent(stack, Locale.US);
    }

    @Test
    void reloadedItemsGetNewTooltips() throws Exception {
        ItemStack stack = sword(5);
        ItemStack before = assertCurrent(stack, Locale.US);
        HItem changed = new HItem(KEY, Items.IRON_SWORD, DataComponentPatch.EMPTY);
        TestPlugin.set(changed, "bonus", new ItemBonus(ItemBonus.Kind.FOOD, 30, Map.of("minecraft:max_health", 4.0)));
        TestPlugin.items(plugin, changed);
        TooltipCache.invalidate();
        assertNotEquals(before.get(DataComponents.LORE), assertCurrent(stack, Locale.US).get(DataComponents.LORE));
    }

    @Test
    void newTranslationsAreShown() {
        ItemStack stack = sword(5);
        ItemStack before = assertCurrent(stack, Locale.US);
        plugin.registerTranslation("hephaestus.item.erethon.cached_sword.flavour", Locale.US, "Never blunt.");
        ItemStack after = assertCurrent(stack, Locale.US);
        assertNotEquals(before.get(DataComponents.LORE), after.get(DataComponents.LORE));
    }
}
