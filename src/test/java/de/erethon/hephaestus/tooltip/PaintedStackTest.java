package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemLibrary;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.translations.TranslationManager;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.bukkit.craftbukkit.CraftRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintedStackTest {

    private static HItem sword;

    @BeforeAll
    static void createItem() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // Servers fill in the default components of all items while they load their data packs
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
        CraftRegistry.setMinecraftRegistry(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        // The plugin class only starts inside a server
        Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Hephaestus plugin = (Hephaestus) ((Unsafe) unsafe.get(null)).allocateInstance(Hephaestus.class);
        Hephaestus.INSTANCE = plugin;
        HItemLibrary library = (HItemLibrary) ((Unsafe) unsafe.get(null)).allocateInstance(HItemLibrary.class);
        set(plugin, "itemLibrary", library);
        set(plugin, "refining", new de.erethon.hephaestus.refining.Refining(plugin));
        TranslationManager translations = new TranslationManager(plugin);
        set(plugin, "translationManager", translations);
        GlobalTranslator.translator().addSource(translations.getTranslationRegistry());
        translations.registerTranslation("hephaestus.item.erethon.sword.category", Locale.US, "Weapon");
        translations.registerTranslation("hephaestus.item.erethon.sword.flavour", Locale.US, "An old blade.");
        translations.registerTranslation("hephaestus.rarity.epic.name", Locale.US, "Epic");
        translations.registerTranslation("hephaestus.tooltip.level", Locale.US, "Level {0}");
        translations.registerTranslation("hephaestus.upgrade.orb.empty_socket", Locale.US, "Empty socket: {0}");
        translations.registerTranslation("hephaestus.upgrade.orb_color.red", Locale.US, "Red");

        Identifier key = Identifier.parse("erethon:sword");
        sword = new HItem(key, Items.IRON_SWORD, DataComponentPatch.EMPTY);
        set(library, "items", new java.util.HashMap<>(Map.of(key, sword)));
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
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
