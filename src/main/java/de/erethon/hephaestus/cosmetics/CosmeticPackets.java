package de.erethon.hephaestus.cosmetics;

import com.mojang.datafixers.util.Pair;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class CosmeticPackets extends ChannelDuplexHandler {

    static final int HOTBAR_SIZE = 9;
    private static final int INVENTORY_HOTBAR_START = 36;

    private final int viewerId;
    private final Map<Integer, CosmeticDefinition> active;

    CosmeticPackets(int viewerId, Map<Integer, CosmeticDefinition> active) {
        this.viewerId = viewerId;
        this.active = active;
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
        if (message instanceof Packet<?> packet && !active.isEmpty()) {
            message = render(packet);
        }
        super.write(context, message, promise);
    }

    @SuppressWarnings("unchecked")
    private <T extends Packet<?>> T render(T packet) {
        Packet<?> rendered = packet;
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Packet<? super ClientGamePacketListener>> contents = new ArrayList<>();
            boolean changed = false;
            for (Packet<? super ClientGamePacketListener> child : bundle.subPackets()) {
                Packet<? super ClientGamePacketListener> updated = render(child);
                contents.add(updated);
                changed |= updated != child;
            }
            if (changed) {
                rendered = new ClientboundBundlePacket(contents);
            }
        } else if (packet instanceof ClientboundSetEquipmentPacket equipment) {
            rendered = renderEquipment(equipment);
        } else {
            CosmeticDefinition cosmetic = active.get(viewerId);
            if (cosmetic != null) {
                rendered = renderHotbar(packet, cosmetic);
            }
        }
        return (T) rendered;
    }

    private Packet<?> renderEquipment(ClientboundSetEquipmentPacket packet) {
        CosmeticDefinition cosmetic = active.get(packet.getEntity());
        if (cosmetic != null) {
            List<Pair<EquipmentSlot, ItemStack>> equipment = packet.getSlots();
            for (int index = 0; index < equipment.size(); index++) {
                Pair<EquipmentSlot, ItemStack> entry = equipment.get(index);
                if (entry.getFirst() != EquipmentSlot.MAINHAND) {
                    continue;
                }
                ItemStack rendered = cosmetic.render(entry.getSecond());
                if (rendered != entry.getSecond()) {
                    var replacement = new ArrayList<>(equipment);
                    replacement.set(index, Pair.of(EquipmentSlot.MAINHAND, rendered));
                    return new ClientboundSetEquipmentPacket(packet.getEntity(), replacement, true);
                }
                break;
            }
        }
        return packet;
    }

    // The holder renders their first-person hand directly from the client hotbar.
    private Packet<?> renderHotbar(Packet<?> packet, CosmeticDefinition cosmetic) {
        if (packet instanceof ClientboundSetPlayerInventoryPacket slot && slot.slot() >= 0 && slot.slot() < HOTBAR_SIZE) {
            ItemStack rendered = cosmetic.render(slot.contents());
            if (rendered != slot.contents()) {
                return new ClientboundSetPlayerInventoryPacket(slot.slot(), rendered);
            }
        }
        if (packet instanceof ClientboundContainerSetSlotPacket slot
                && slot.getContainerId() == 0 && isInventoryHotbarSlot(slot.getSlot())) {
            ItemStack rendered = cosmetic.render(slot.getItem());
            if (rendered != slot.getItem()) {
                return new ClientboundContainerSetSlotPacket(0, slot.getStateId(), slot.getSlot(), rendered);
            }
        }
        if (packet instanceof ClientboundContainerSetContentPacket content && content.containerId() == 0) {
            List<ItemStack> items = content.items();
            List<ItemStack> replacement = null;
            for (int slot = INVENTORY_HOTBAR_START; slot < Math.min(items.size(), INVENTORY_HOTBAR_START + HOTBAR_SIZE); slot++) {
                ItemStack original = items.get(slot);
                ItemStack rendered = cosmetic.render(original);
                if (rendered != original) {
                    if (replacement == null) {
                        replacement = new ArrayList<>(items);
                    }
                    replacement.set(slot, rendered);
                }
            }
            if (replacement != null) {
                return new ClientboundContainerSetContentPacket(0, content.stateId(), replacement, content.carriedItem());
            }
        }
        return packet;
    }

    private boolean isInventoryHotbarSlot(int slot) {
        return slot >= INVENTORY_HOTBAR_START && slot < INVENTORY_HOTBAR_START + HOTBAR_SIZE;
    }
}
