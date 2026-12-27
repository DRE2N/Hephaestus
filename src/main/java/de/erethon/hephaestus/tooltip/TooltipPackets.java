package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.Hephaestus;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.world.item.ItemStack;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.logging.Level;

/** Paints the tooltips of all items on their way into the inventories and menus of one player. */
final class TooltipPackets extends ChannelDuplexHandler {

    private final Player player;

    TooltipPackets(Player player) {
        this.player = player;
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
        super.write(context, paint(message), promise);
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        // Also without the pack: the client may still hold copies from before it was removed
        if (message instanceof ServerboundSetCreativeModeSlotPacket slot) {
            ItemStack plain = guarded(slot.itemStack(), ItemTooltip::restore);
            if (plain != slot.itemStack()) {
                message = new ServerboundSetCreativeModeSlotPacket(slot.slotNum(), plain);
            }
        }
        super.channelRead(context, message);
    }

    private Object paint(Object message) {
        return switch (message) {
            case ClientboundContainerSetContentPacket content when TooltipListener.hasPack(player) -> {
                List<ItemStack> items = new ArrayList<>(content.items().size());
                content.items().forEach(item -> items.add(paint(item)));
                yield new ClientboundContainerSetContentPacket(content.containerId(), content.stateId(), items, paint(content.carriedItem()));
            }
            case ClientboundContainerSetSlotPacket slot when TooltipListener.hasPack(player) ->
                    new ClientboundContainerSetSlotPacket(slot.getContainerId(), slot.getStateId(), slot.getSlot(), paint(slot.getItem()));
            case ClientboundSetPlayerInventoryPacket slot when TooltipListener.hasPack(player) ->
                    new ClientboundSetPlayerInventoryPacket(slot.slot(), paint(slot.contents()));
            case ClientboundSetCursorItemPacket cursor when TooltipListener.hasPack(player) ->
                    new ClientboundSetCursorItemPacket(paint(cursor.contents()));
            default -> message;
        };
    }

    private ItemStack paint(ItemStack stack) {
        Locale locale = player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return guarded(stack, item -> ItemTooltip.paint(item, locale));
    }

    /** A tooltip that cannot be drawn must not disconnect the player. */
    private ItemStack guarded(ItemStack stack, UnaryOperator<ItemStack> change) {
        try {
            return change.apply(stack);
        } catch (RuntimeException exception) {
            Hephaestus.INSTANCE.getLogger().log(Level.WARNING, "Could not draw the tooltip of " + stack, exception);
            return stack;
        }
    }
}
