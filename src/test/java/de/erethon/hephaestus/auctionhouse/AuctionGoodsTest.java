package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuctionGoodsTest {

    private static HItem sword;
    private static HItem ring;
    private static HItem bar;

    @BeforeAll
    static void createItems() throws Exception {
        Hephaestus plugin = TestPlugin.create();
        sword = new HItem(Identifier.parse("erethon:sword"), Items.IRON_SWORD, DataComponentPatch.EMPTY);
        ring = new HItem(Identifier.parse("erethon:ring"), Items.PAPER, DataComponentPatch.EMPTY);
        ring.getTags().add("ring");
        bar = new HItem(Identifier.parse("erethon:bar"), Items.IRON_INGOT, DataComponentPatch.EMPTY);
        TestPlugin.items(plugin, sword, ring, bar);
    }

    @Test
    void gearIsAlwaysASinglePiece() {
        assertTrue(AuctionGoods.isIndividual(sword.createStack()));
        assertTrue(AuctionGoods.isIndividual(ring.createStack()));
        assertEquals(AuctionGoods.Kind.JEWELRY, AuctionGoods.kind(ring));
    }

    @Test
    void materialsAreAllTheSame() {
        assertFalse(AuctionGoods.isIndividual(bar.createStack(5)));
        // Read again from a stack, as from an inventory
        assertFalse(AuctionGoods.isIndividual(new HItemStack(bar, bar.createStack(3).getVanillaStack().copy())));
    }

    @Test
    void aMaterialWithValuesOfItsOwnIsASinglePiece() {
        assertTrue(AuctionGoods.isIndividual(bar.createStack(1, 7)));
        HItemStack named = bar.createStack();
        named.getVanillaStack().set(DataComponents.CUSTOM_NAME, Component.literal("Lucky bar"));
        assertTrue(AuctionGoods.isIndividual(named));
    }
}
