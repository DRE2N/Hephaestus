package de.erethon.hephaestus.tooltip;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.spellbook.spells.vfx.SkillVfx;
import io.netty.channel.Channel;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/** Connects players to TooltipPackets and sends their items again when the look of the tooltips changes. */
public final class TooltipListener implements Listener {

    private static final String HANDLER = "hephaestus_tooltips";

    private final Hephaestus plugin;

    public TooltipListener(Hephaestus plugin) {
        this.plugin = plugin;
    }

    /** Whether the player has the Erethon pack. Without it the fonts and backgrounds would be missing. */
    static boolean hasPack(Player player) {
        return player.hasMetadata(SkillVfx.LOADED_METADATA);
    }

    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getOnlinePlayers().forEach(this::connect);
    }

    public void close() {
        plugin.getServer().getOnlinePlayers().forEach(this::disconnect);
    }

    private void connect(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        if (handle.connection == null) {
            return;
        }
        Channel channel = handle.connection.connection.channel;
        channel.eventLoop().execute(() -> {
            var pipeline = channel.pipeline();
            if (pipeline.get("packet_handler") != null && pipeline.get(HANDLER) == null) {
                pipeline.addBefore("packet_handler", HANDLER, new TooltipPackets(player));
            }
        });
        refresh(player);
    }

    private void disconnect(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        if (handle.connection != null) {
            Channel channel = handle.connection.connection.channel;
            channel.eventLoop().execute(() -> {
                if (channel.pipeline().get(HANDLER) != null) {
                    channel.pipeline().remove(HANDLER);
                }
            });
        }
    }

    private void refresh(Player player) {
        // The next tick, when Hecate has noted the pack and the player has the new language
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.updateInventory();
            }
        });
    }

    @EventHandler
    private void onJoin(PlayerJoinEvent event) {
        connect(event.getPlayer());
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        disconnect(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onPack(PlayerResourcePackStatusEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler
    private void onLocale(PlayerLocaleChangeEvent event) {
        refresh(event.getPlayer());
    }
}
