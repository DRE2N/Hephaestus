package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.translations.TranslationManager;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintedStackTest {

    private static HItem sword;

    @BeforeAll
    static void createItem() throws Exception {
        Hephaestus plugin = TestPlugin.create();
        TranslationManager translations = plugin.getTranslationManager();
        translations.registerTranslation("hephaestus.item.erethon.sword.category", Locale.US, "Weapon");
        translations.registerTranslation("hephaestus.item.erethon.sword.flavour", Locale.US, "An old blade.");
        translations.registerTranslation("hephaestus.rarity.epic.name", Locale.US, "Epic");
        translations.registerTranslation("hephaestus.tooltip.level", Locale.US, "Level {0}");
        translations.registerTranslation("hephaestus.upgrade.orb.empty_socket", Locale.US, "Empty socket: {0}");
        translations.registerTranslation("hephaestus.upgrade.orb_color.red", Locale.US, "Red");

        sword = new HItem(Identifier.parse("erethon:sword"), Items.IRON_SWORD, DataComponentPatch.EMPTY);
        TestPlugin.items(plugin, sword);
    }

    private static ItemStack sword() {
        HItemStack stack = new HItemStack(sword);
        stack.setItemLevel(5);
        stack.setRarity(HRarity.EPIC);
        stack.applySocketPattern("R");
        stack.updateVisuals();
        return stack.getVanillaStack();
    }

    private static List<String> lore(ItemStack stack) {
        return stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                .map(line -> PlainTextComponentSerializer.plainText().serialize(PaperAdventure.asAdventure(line))).toList();
    }

    @Test
    void paintsTheDescriptionAndLeavesTheItemAlone() {
        ItemStack stack = sword();
        ItemStack before = stack.copy();
        ItemStack painted = ItemTooltip.paint(stack, Locale.US);
        assertEquals("hephaestus:item_epic", painted.get(DataComponents.TOOLTIP_STYLE).toString());
        List<String> lines = lore(painted);
        assertEquals("EPIC  •  WEAPON  •  LEVEL 5", lines.getFirst());
        assertTrue(lines.stream().anyMatch(line -> line.endsWith("Empty socket: Red")), lines.toString());
        assertEquals("An old blade.", lines.getLast());
        assertTrue(ItemStack.isSameItemSameComponents(before, stack));
        assertTrue(ItemStack.isSameItemSameComponents(painted, ItemTooltip.paint(stack, Locale.US)));
    }

    @Test
    void keepsTheLinesThatMenusAdd() {
        ItemStack stack = sword();
        List<Component> lines = new ArrayList<>(stack.get(DataComponents.LORE).lines());
        lines.add(Component.empty());
        lines.add(Component.literal("Click to buy"));
        stack.set(DataComponents.LORE, new ItemLore(lines));
        List<String> painted = lore(ItemTooltip.paint(stack, Locale.US));
        assertEquals("EPIC  •  WEAPON  •  LEVEL 5", painted.getFirst());
        assertEquals("Click to buy", painted.getLast());
    }

    @Test
    void creativeCopiesBecomeThePlainItemAgain() {
        ItemStack stack = sword();
        ItemStack restored = ItemTooltip.restore(ItemTooltip.paint(stack, Locale.US));
        assertNull(restored.get(DataComponents.TOOLTIP_STYLE));
        assertEquals(lore(stack), lore(restored));
        assertEquals(5, HItemStack.read(sword, restored).getItemLevel());

        ItemStack stone = new ItemStack(Items.STONE);
        ItemStack painted = ItemTooltip.paint(stone, Locale.US);
        assertEquals("hephaestus:item_common_plain", painted.get(DataComponents.TOOLTIP_STYLE).toString());
        assertTrue(ItemStack.isSameItemSameComponents(stone, ItemTooltip.restore(painted)),
                () -> ItemTooltip.restore(painted).getComponentsPatch().toString());
    }

    @Test
    void leavesSkillsAlone() {
        ItemStack skill = new ItemStack(Items.PAPER);
        skill.set(DataComponents.TOOLTIP_STYLE, Identifier.parse("hecate:spell"));
        assertSame(skill, ItemTooltip.paint(skill, Locale.US));
        assertSame(skill, ItemTooltip.restore(skill));
    }

    @Test
    void ordinaryVanillaItemsStack() {
        HItem bread = new HItem(Identifier.parse("minecraft:bread"), Items.BREAD, DataComponentPatch.EMPTY);
        ItemStack crafted = new ItemStack(Items.BREAD);
        ItemStack dropped = bread.rollRandomStack().getVanillaStack();
        assertTrue(ItemStack.isSameItemSameComponents(crafted, dropped), () -> dropped.getComponentsPatch().toString());

        // Bread from before still carries our data
        CompoundTag data = new CompoundTag();
        data.putInt("level", 0);
        data.putString("rarity", "COMMON");
        data.putInt("maxUpgrades", 0);
        data.putString("playerAddedName", "");
        data.putString("playerAddedFlavourText", "");
        CompoundTag tag = new CompoundTag();
        tag.putString("hephaestus-id", "minecraft:bread");
        tag.put("hephaestus-data", data);
        ItemStack old = new ItemStack(Items.BREAD);
        CustomData.set(DataComponents.CUSTOM_DATA, old, tag);
        ItemStack loaded = new HItemStack(bread, old).getVanillaStack();
        assertTrue(ItemStack.isSameItemSameComponents(crafted, loaded), () -> loaded.getComponentsPatch().toString());

        HItemStack special = new HItemStack(bread);
        special.setRarity(HRarity.EPIC);
        assertEquals(HRarity.EPIC, HItemStack.read(bread, special.getVanillaStack()).getRarity());
    }
}
