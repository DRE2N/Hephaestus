package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The cheap lookup has to find what the full one finds. */
class ItemLookupTest {

    private static HItem sword;
    private static HItem bread;

    @BeforeAll
    static void createItems() throws Exception {
        Hephaestus plugin = TestPlugin.create();
        sword = new HItem(Identifier.parse("erethon:sword"), Items.IRON_SWORD, DataComponentPatch.EMPTY);
        bread = new HItem(Identifier.parse("minecraft:bread"), Items.BREAD, DataComponentPatch.EMPTY);
        TestPlugin.items(plugin, sword, bread);
    }

    private static ItemStack withData(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString(id == null ? "other-plugin" : "hephaestus-id", id == null ? "data" : id);
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
        return stack;
    }

    private static ItemStack leveledSword() {
        HItemStack stack = new HItemStack(sword);
        stack.setItemLevel(12);
        stack.applySocketPattern("RB");
        return stack.getVanillaStack();
    }

    private static List<ItemStack> stacks() {
        return new ArrayList<>(List.of(leveledSword(), withData("erethon:sword"), withData("erethon:deleted"), withData(null),
                new ItemStack(Items.BREAD, 3), new ItemStack(Items.STONE), ItemStack.EMPTY));
    }

    @Test
    void findsTheSameItemAsTheFullLookup() {
        for (ItemStack stack : stacks()) {
            HItemStack full = Hephaestus.getStack(CraftItemStack.asBukkitMirror(stack.copy()));
            HItem expected = full == null ? null : full.getItem();
            assertSame(expected, Hephaestus.getItem(stack), stack.toString());
            assertSame(expected, Hephaestus.getItem(CraftItemStack.asBukkitMirror(stack)), stack.toString());
        }
        assertSame(sword, Hephaestus.getItem(leveledSword()));
        assertSame(bread, Hephaestus.getItem(new ItemStack(Items.BREAD)));
        assertNull(Hephaestus.getItem((org.bukkit.inventory.ItemStack) null));
    }

    @Test
    void lookingDoesNotTouchTheStack() {
        for (ItemStack stack : stacks()) {
            String before = stack.getComponentsPatch().toString();
            HItem item = Hephaestus.getItem(stack);
            if (item != null) {
                HItemStack.requiredLevel(item, stack);
            }
            assertEquals(before, stack.getComponentsPatch().toString());
        }
    }

    @Test
    void requiredLevelIsThatOfTheFullItem() {
        for (ItemStack stack : stacks()) {
            HItem item = Hephaestus.getItem(stack);
            if (item != null) {
                assertEquals(Hephaestus.getStack(CraftItemStack.asBukkitMirror(stack)).getRequiredLevel(), HItemStack.requiredLevel(item, stack));
            }
        }
        assertEquals(12, HItemStack.requiredLevel(sword, leveledSword()));
    }
}
