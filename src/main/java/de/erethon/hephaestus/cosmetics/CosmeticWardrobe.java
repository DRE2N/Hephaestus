package de.erethon.hephaestus.cosmetics;

import com.mojang.datafixers.util.Pair;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.events.PlayerSelectedCharacterEvent;
import de.erethon.hephaestus.Hephaestus;
import io.netty.channel.Channel;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.TranslationStore;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Pattern;

public final class CosmeticWardrobe implements Listener {

    private static final String HANDLER = "hephaestus_wardrobe";
    private static final Pattern COSMETIC_ID = Pattern.compile("[a-z0-9][a-z0-9_-]*");
    private static final Pattern GRANT_SOURCE = Pattern.compile("[a-z0-9][a-z0-9_:-]{0,127}");
    private static final int PREVIEW_BACK_SLOT = 0;
    private static final int PREVIEW_APPLY_SLOT = 6;

    private final Hephaestus plugin;
    private final CosmeticStore store;
    private Map<String, CosmeticDefinition> definitions;
    private TranslationStore<MessageFormat> names;
    private final WardrobeView view;
    private final Map<Integer, CosmeticDefinition> active = new ConcurrentHashMap<>();

    public CosmeticWardrobe(Hephaestus plugin) throws IOException, InvalidConfigurationException {
        this.plugin = plugin;
        this.store = new CosmeticStore(plugin.getDataFolder().toPath().resolve("wardrobes"));
        installDefinitions(parseDefinitions(readDefinitions(), plugin.getLogger()::warning));
        this.view = new WardrobeView(plugin, this);
    }

    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getCommandMap().register("hephaestus", new WardrobeCommand(this));
        plugin.getServer().getOnlinePlayers().forEach(this::connect);
    }

    public void close() {
        GlobalTranslator.translator().removeSource(names);
        Set<Integer> renderedPlayers = Set.copyOf(active.keySet());
        active.clear();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Preview) {
                player.closeInventory();
            }
            disconnect(player);
            if (renderedPlayers.contains(player.getEntityId())) {
                sendAppearance(player);
            }
        }
    }

    static Component message(Player player, String key, Component... arguments) {
        return readable(player, Component.translatable("hephaestus.wardrobe." + key, arguments));
    }

    static Component readable(Player player, Component component) {
        Locale locale = player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return GlobalTranslator.render(component, locale);
    }

    List<String> ids() {
        return List.copyOf(definitions.keySet());
    }

    void show(Player player) throws IOException {
        view.show(player, 0);
    }

    /** One appearance as a profile shows it. */
    public record Appearance(@NotNull String id, @NotNull Component name, @NotNull Key model, boolean free, boolean unlocked) {
    }

    /** Every appearance there is and whether the account may wear it. The player does not have to be online. */
    public @NotNull List<Appearance> appearances(@NotNull UUID account) throws IOException {
        YamlConfiguration data = store.load(account);
        return definitions.values().stream()
                .map(definition -> new Appearance(definition.id(), Component.translatable(definition.nameKey()),
                        Key.key(definition.model().toString()), definition.free(), owns(data, definition)))
                .toList();
    }

    record Entry(CosmeticDefinition definition, boolean unlocked, boolean equipped) {
    }

    List<Entry> entries(Player player) throws IOException {
        YamlConfiguration data = store.load(player.getUniqueId());
        HCharacter character = currentCharacter(player);
        String selected = character == null ? null : data.getString(selectionPath(character));
        var held = handle(player).getMainHandItem();
        return definitions.values().stream().filter(definition -> definition.supports(held))
                .map(definition -> {
                    boolean unlocked = owns(data, definition);
                    return new Entry(definition, unlocked, unlocked && definition.id().equals(selected));
                }).toList();
    }

    /** Account grants are source-specific. Call on the server thread. */
    public boolean grant(UUID account, String cosmeticId, String source) throws IOException {
        return changeGrant(account, cosmeticId, source, true);
    }

    /** Removes just one grant. Other sources can still unlock the same cosmetic. */
    public boolean revoke(UUID account, String cosmeticId, String source) throws IOException {
        return changeGrant(account, cosmeticId, source, false);
    }

    private boolean changeGrant(UUID account, String cosmeticId, String source, boolean grant) throws IOException {
        if (!plugin.getServer().isPrimaryThread()) {
            throw new IllegalStateException("Wardrobe grants must run on the server thread");
        }
        if (!definitions.containsKey(cosmeticId) || !GRANT_SOURCE.matcher(source).matches()) {
            throw new IllegalArgumentException("Unknown appearance or invalid grant source");
        }
        YamlConfiguration data = store.load(account);
        if (!CosmeticStore.changeGrant(data, cosmeticId, source, grant)) {
            return false;
        }
        store.save(account, data);
        Player player = plugin.getServer().getPlayer(account);
        if (player != null) {
            refresh(player, data);
        }
        return true;
    }

    private boolean owns(YamlConfiguration data, CosmeticDefinition definition) {
        return definition.free() || !CosmeticStore.sources(data, definition.id()).isEmpty();
    }

    void preview(Player player, String id, int page) throws IOException {
        CosmeticDefinition definition = definitions.get(id);
        HCharacter character = currentCharacter(player);
        var held = handle(player).getMainHandItem();
        if (character == null || character.isInCastMode()) {
            player.sendMessage(message(player, "character_required"));
        } else if (definition == null || !definition.supports(held)) {
            player.sendMessage(message(player, "incompatible"));
        } else {
            boolean unlocked = owns(store.load(player.getUniqueId()), definition);
            Preview preview = new Preview(player, definition, character.getCharacterID(), unlocked, page);
            ItemStack back = new ItemStack(Material.ARROW);
            back.editMeta(meta -> meta.customName(message(player, "back")));
            preview.inventory.setItem(PREVIEW_BACK_SLOT, back);
            preview.inventory.setItem(2, CraftItemStack.asBukkitCopy(held));
            preview.inventory.setItem(PREVIEW_APPLY_SLOT, CraftItemStack.asBukkitCopy(definition.render(held)));
            player.closeDialog();
            player.openInventory(preview.inventory);
            player.sendMessage(message(player, unlocked ? "preview_unlocked" : "preview_locked"));
        }
    }

    void apply(Player player, String id, UUID expectedCharacter) throws IOException {
        HCharacter character = currentCharacter(player);
        if (character == null || character.isInCastMode()
                || (expectedCharacter != null && !expectedCharacter.equals(character.getCharacterID()))) {
            player.sendMessage(message(player, "character_required"));
            return;
        }
        CosmeticDefinition definition = definitions.get(id);
        if (definition == null || !definition.supports(handle(player).getMainHandItem())) {
            player.sendMessage(message(player, "incompatible"));
            return;
        }
        UUID account = player.getUniqueId();
        YamlConfiguration data = store.load(account);
        if (!owns(data, definition)) {
            player.sendMessage(message(player, "locked"));
            return;
        }
        data.set(selectionPath(character), id);
        store.save(account, data);
        refresh(player, data);
        player.sendMessage(message(player, "applied", Component.translatable(definition.nameKey())));
    }

    void reset(Player player) throws IOException {
        HCharacter character = currentCharacter(player);
        if (character == null) {
            player.sendMessage(message(player, "character_required"));
            return;
        }
        UUID account = player.getUniqueId();
        YamlConfiguration data = store.load(account);
        data.set(selectionPath(character), null);
        store.save(account, data);
        refresh(player, data);
        player.sendMessage(message(player, "reset"));
    }

    private String selectionPath(HCharacter character) {
        return "characters." + character.getCharacterID() + ".main-hand";
    }

    private HCharacter currentCharacter(Player player) {
        return Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
    }

    private void refresh(Player player, YamlConfiguration data) {
        HCharacter character = currentCharacter(player);
        CosmeticDefinition selected = null;
        if (character != null && player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR) {
            String id = data.getString(selectionPath(character));
            CosmeticDefinition definition = definitions.get(id);
            if (definition != null && owns(data, definition)) {
                selected = definition;
            }
        }
        int entityId = player.getEntityId();
        CosmeticDefinition previous = selected == null ? active.remove(entityId) : active.put(entityId, selected);
        if (previous != null || selected != null) {
            sendAppearance(player);
        }
    }

    private void refresh(Player player) {
        try {
            refresh(player, store.load(player.getUniqueId()));
        } catch (IOException exception) {
            if (active.remove(player.getEntityId()) != null) {
                sendAppearance(player);
            }
            reportFailure(player, exception);
        }
    }

    void reportFailure(Player player, IOException exception) {
        plugin.getLogger().log(Level.WARNING, "Could not access wardrobe for " + player.getUniqueId(), exception);
        player.sendMessage(message(player, "unavailable"));
    }

    private void sendAppearance(Player player) {
        ServerPlayer serverPlayer = handle(player);
        if (serverPlayer.connection == null) {
            return;
        }
        sendHotbar(serverPlayer);
        var equipment = new ClientboundSetEquipmentPacket(serverPlayer.getId(),
                List.of(Pair.of(EquipmentSlot.MAINHAND, serverPlayer.getMainHandItem().copy())), true);
        serverPlayer.level().getChunkSource().sendToTrackingPlayers(serverPlayer, equipment);
    }

    private void sendHotbar(ServerPlayer serverPlayer) {
        var inventory = serverPlayer.getInventory();
        for (int slot = 0; slot < CosmeticPackets.HOTBAR_SIZE; slot++) {
            serverPlayer.connection.send(new ClientboundSetPlayerInventoryPacket(slot, inventory.getItem(slot).copy()));
        }
    }

    private ServerPlayer handle(Player player) {
        return ((CraftPlayer) player).getHandle();
    }

    private void connect(Player player) {
        ServerPlayer serverPlayer = handle(player);
        if (serverPlayer.connection == null) {
            return;
        }
        Channel channel = serverPlayer.connection.connection.channel;
        int entityId = serverPlayer.getId();
        channel.eventLoop().execute(() -> {
            var pipeline = channel.pipeline();
            if (pipeline.get("packet_handler") != null && pipeline.get(HANDLER) == null) {
                pipeline.addBefore("packet_handler", HANDLER, new CosmeticPackets(entityId, active));
            }
        });
        refreshNextTick(player);
    }

    private void disconnect(Player player) {
        active.remove(player.getEntityId());
        ServerPlayer serverPlayer = handle(player);
        if (serverPlayer.connection != null) {
            Channel channel = serverPlayer.connection.connection.channel;
            channel.eventLoop().execute(() -> {
                if (channel.pipeline().get(HANDLER) != null) {
                    channel.pipeline().remove(HANDLER);
                }
            });
        }
    }

    private void refreshNextTick(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                refresh(player);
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

    @EventHandler
    private void onCharacterSelected(PlayerSelectedCharacterEvent event) {
        refreshNextTick(event.getPlayer());
    }

    @EventHandler
    private void onRespawn(PlayerRespawnEvent event) {
        refreshNextTick(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onGameModeChanged(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if ((event.getNewGameMode() == GameMode.CREATIVE || event.getNewGameMode() == GameMode.SPECTATOR)
                && active.remove(player.getEntityId()) != null) {
            sendAppearance(player);
        }
        refreshNextTick(event.getPlayer());
    }

    @EventHandler
    private void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player && active.containsKey(player.getEntityId())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && active.containsKey(player.getEntityId())) {
                    sendHotbar(handle(player));
                }
            });
        }
    }

    @EventHandler
    private void onPreviewClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Preview preview)) {
            return;
        }
        event.setCancelled(true);
        boolean apply = preview.unlocked && event.getRawSlot() == PREVIEW_APPLY_SLOT;
        if (!event.isLeftClick() || (!apply && event.getRawSlot() != PREVIEW_BACK_SLOT)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder(false) != preview) {
                return;
            }
            player.closeInventory();
            try {
                if (apply) {
                    apply(player, preview.definition.id(), preview.character);
                }
                view.show(player, preview.page);
            } catch (IOException exception) {
                reportFailure(player, exception);
            }
        });
    }

    @EventHandler
    private void onPreviewDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Preview) {
            event.setCancelled(true);
        }
    }

    public void reloadDefinitions() throws IOException, InvalidConfigurationException {
        installDefinitions(parseDefinitions(readDefinitions(), CosmeticWardrobe::rejectDefinition));
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Preview) {
                player.closeInventory();
            }
            refresh(player);
        }
    }

    public static void validateDefinitions(ConfigurationSection config) {
        parseDefinitions(config, CosmeticWardrobe::rejectDefinition);
    }

    private static void rejectDefinition(String message) {
        throw new IllegalArgumentException(message);
    }

    private void installDefinitions(Definitions content) {
        if (names != null) {
            GlobalTranslator.translator().removeSource(names);
        }
        definitions = content.entries();
        names = content.names();
        GlobalTranslator.translator().addSource(names);
    }

    private YamlConfiguration readDefinitions() throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), "cosmetics.yml");
        if (!file.exists()) {
            plugin.saveResource("cosmetics.yml", false);
        }
        YamlConfiguration config = new YamlConfiguration();
        config.load(file);
        return config;
    }

    private static Definitions parseDefinitions(ConfigurationSection config, Consumer<String> invalid) {
        Map<String, CosmeticDefinition> result = new LinkedHashMap<>();
        TranslationStore<MessageFormat> names = TranslationStore.messageFormat(Key.key("hephaestus", "cosmetics"));
        for (String id : config.getKeys(false)) {
            ConfigurationSection section = config.getConfigurationSection(id);
            Identifier model = section == null ? null : Identifier.tryParse(section.getString("model", ""));
            if (!COSMETIC_ID.matcher(id).matches() || model == null || section.getString("model", "").isBlank()) {
                invalid.accept(id + " must have a valid cosmetic ID and item model.");
                continue;
            }
            if (!(section.get("items") instanceof List<?> items) || items.isEmpty()
                    || items.stream().anyMatch(item -> !(item instanceof String key)
                            || !key.contains(":") || Identifier.tryParse(key) == null)) {
                invalid.accept(id + " must list compatible namespaced item IDs.");
                continue;
            }
            if (!section.isString("name.en") || section.getString("name.en", "").isBlank()
                    || !section.isString("name.de") || section.getString("name.de", "").isBlank()) {
                invalid.accept(id + " must have English and German names.");
                continue;
            }
            if (section.contains("unlocked-by-default") && !section.isBoolean("unlocked-by-default")) {
                invalid.accept(id + " unlocked-by-default must be true or false.");
                continue;
            }
            String nameKey = "hephaestus.cosmetic." + id;
            try {
                MessageFormat english = new MessageFormat(section.getString("name.en"));
                MessageFormat german = new MessageFormat(section.getString("name.de"));
                names.register(nameKey, Locale.US, english);
                names.register(nameKey, Locale.GERMANY, german);
            } catch (IllegalArgumentException exception) {
                invalid.accept(id + " has an invalid translated name: " + exception.getMessage());
                continue;
            }
            result.put(id, new CosmeticDefinition(id, nameKey, model, Set.copyOf(section.getStringList("items")),
                    section.getBoolean("unlocked-by-default")));
        }
        return new Definitions(Collections.unmodifiableMap(result), names);
    }

    private record Definitions(Map<String, CosmeticDefinition> entries, TranslationStore<MessageFormat> names) {}

    private final class Preview implements InventoryHolder {
        private final CosmeticDefinition definition;
        private final UUID character;
        private final boolean unlocked;
        private final Inventory inventory;
        private final int page;

        private Preview(Player player, CosmeticDefinition definition, UUID character, boolean unlocked, int page) {
            this.definition = definition;
            this.character = character;
            this.unlocked = unlocked;
            this.page = page;
            inventory = plugin.getServer().createInventory(this, 9,
                    message(player, "preview_title", Component.translatable(definition.nameKey())));
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }
}
