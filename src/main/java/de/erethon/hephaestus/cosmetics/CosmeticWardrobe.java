package de.erethon.hephaestus.cosmetics;

import com.mojang.datafixers.util.Pair;
import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.events.PlayerSelectedCharacterEvent;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import de.erethon.spellbook.spells.vfx.HeldWeapon;
import io.netty.channel.Channel;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.TranslationStore;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import org.bukkit.Bukkit;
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
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Pattern;

public final class CosmeticWardrobe implements Listener {

    private static final String HANDLER = "hephaestus_wardrobe";
    private static final Pattern COSMETIC_ID = Pattern.compile("[a-z0-9][a-z0-9_-]*");
    private static final Pattern GRANT_SOURCE = Pattern.compile("[a-z0-9][a-z0-9_:-]{0,127}");
    private static final int PREVIEW_BACK_SLOT = 0;
    private static final int PREVIEW_ORIGINAL_SLOT = 2;
    private static final int PREVIEW_APPLY_SLOT = 6;
    private static final int PREVIEW_OFFER_SLOT = 8;
    private static final String BOUGHT = "bought:herone";
    private static final int READ_SECONDS = 5;

    private final Hephaestus plugin;
    private final CosmeticDatabase database;
    private volatile Map<String, CosmeticDefinition> definitions;
    private TranslationStore<MessageFormat> names;
    private final WardrobeView view;
    private final Map<Integer, CosmeticDefinition> active = new ConcurrentHashMap<>();
    /** The accounts that are online. Only changed on the main thread. */
    private final Map<UUID, CosmeticData> loaded = new ConcurrentHashMap<>();
    /** What the chat shows, by account. It asks on another thread. */
    private final Map<UUID, Component> titles = new ConcurrentHashMap<>();
    private final Set<UUID> buying = new HashSet<>();

    public CosmeticWardrobe(Hephaestus plugin) throws IOException, InvalidConfigurationException {
        this.plugin = plugin;
        installDefinitions(parseDefinitions(readDefinitions(), plugin.getLogger()::warning));
        this.view = new WardrobeView(plugin, this);
        YamlConfiguration env = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
        try {
            this.database = new CosmeticDatabase(new BedrockDBConnection(env.getString("dbUrl"), env.getString("dbUser"), env.getString("dbPassword"),
                    "org.postgresql.ds.PGSimpleDataSource", CosmeticDatabase.CONNECTIONS, 1),
                    plugin.getDataFolder().toPath().resolve("wardrobes"), plugin.getLogger());
        } catch (RuntimeException exception) {
            GlobalTranslator.translator().removeSource(names);
            throw new IOException("No connection to the database for the wardrobe", exception);
        }
    }

    public void enable() {
        HeldWeapon.setAppearance(this::withAppearance);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getCommandMap().register("hephaestus", new WardrobeCommand(this));
        plugin.getServer().getOnlinePlayers().forEach(this::connect);
        if (plugin.getServer().getPluginManager().isPluginEnabled("Aergia")) {
            TitlePlaceholder.register(this);
        }
    }

    /** The item as others see it in the hand of the player. Changes nothing in the inventory. */
    private ItemStack withAppearance(Player holder, ItemStack item) {
        CosmeticDefinition cosmetic = active.get(holder.getEntityId());
        return cosmetic == null ? item : CraftItemStack.asBukkitCopy(cosmetic.render(CraftItemStack.asNMSCopy(item)));
    }

    public void close() {
        HeldWeapon.setAppearance(null);
        if (plugin.getServer().getPluginManager().isPluginEnabled("Aergia")) {
            TitlePlaceholder.unregister();
        }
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
        database.close();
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
        view.show(player, Type.LOOK, 0);
    }

    void showTitles(Player player) throws IOException {
        view.show(player, Type.TITLE, 0);
    }

    public enum Type {
        /** Changes how the item in the main hand looks. */
        LOOK,
        /** Stands next to the name. */
        TITLE
    }

    /** One appearance as a profile shows it. */
    public record Appearance(@NotNull String id, @NotNull Component name, @NotNull Key model, boolean free, boolean unlocked) {
    }

    /**
     * Every appearance there is and whether the account may wear it, without titles. The player does not have to be
     * online, but then this waits for the database and must not run on the main thread.
     */
    public @NotNull List<Appearance> appearances(@NotNull UUID account) throws IOException {
        CosmeticData data = read(account);
        return definitions.values().stream().filter(definition -> definition.type() == Type.LOOK)
                .map(definition -> new Appearance(definition.id(), Component.translatable(definition.nameKey()),
                        Key.key(definition.model().toString()), definition.free(), data.owns(definition)))
                .toList();
    }

    /**
     * Something that can be bought.
     *
     * @param marks price in the chronicle, 0 if it does not have it
     * @param price price in herone, 0 if it is not for sale
     */
    public record Offer(@NotNull String id, @NotNull Type type, @NotNull Component name, int marks, long price, boolean owned) {
    }

    /** Every look and title that is sold for marks or herone. Reads like {@link #appearances}. */
    public @NotNull List<Offer> offers(@NotNull UUID account) throws IOException {
        CosmeticData data = read(account);
        return definitions.values().stream().filter(definition -> definition.marks() > 0 || definition.price() > 0)
                .map(definition -> new Offer(definition.id(), definition.type(), definition.name(), definition.marks(), definition.price(), data.owns(definition)))
                .toList();
    }

    /** Whether the account may wear a look or title. Reads like {@link #appearances}. */
    public boolean owns(@NotNull UUID account, @NotNull String id) throws IOException {
        CosmeticDefinition definition = definitions.get(id);
        return definition != null && read(account).owns(definition);
    }

    /** The title next to the name of an online player, or null. For any thread. */
    public @Nullable Component title(@NotNull UUID account) {
        return titles.get(account);
    }

    private CosmeticData read(UUID account) throws IOException {
        CosmeticData data = loaded.get(account);
        if (data != null) {
            return data;
        }
        if (plugin.getServer().isPrimaryThread()) {
            throw new IOException("The wardrobe of " + account + " is not loaded");
        }
        try {
            return database.load(account).get(READ_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while reading the wardrobe of " + account, exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new IOException("Could not read the wardrobe of " + account, exception);
        }
    }

    /** What the player has, or an error and another try if it is not there yet. */
    private CosmeticData data(Player player) throws IOException {
        CosmeticData data = loaded.get(player.getUniqueId());
        if (data == null) {
            load(player.getUniqueId());
            throw new IOException("The wardrobe is not loaded yet");
        }
        return data;
    }

    private void load(UUID account) {
        database.load(account).whenComplete((data, error) -> sync(() -> {
            Player player = plugin.getServer().getPlayer(account);
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not load the wardrobe of " + account, error);
            } else if (player != null) {
                change(player, data);
            }
        }));
    }

    private void change(Player player, CosmeticData data) {
        loaded.put(player.getUniqueId(), data);
        refresh(player, data);
    }

    private void sync(Runnable task) {
        if (plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }

    record Entry(CosmeticDefinition definition, boolean unlocked, boolean equipped) {
    }

    List<Entry> entries(Player player, Type type) throws IOException {
        CosmeticData data = data(player);
        HCharacter character = currentCharacter(player);
        String selected = character == null ? null : data.worn(character.getCharacterID(), slot(type));
        var held = handle(player).getMainHandItem();
        return definitions.values().stream().filter(definition -> definition.type() == type && (type == Type.TITLE || definition.supports(held)))
                .map(definition -> {
                    boolean unlocked = data.owns(definition);
                    return new Entry(definition, unlocked, unlocked && definition.id().equals(selected));
                }).toList();
    }

    /**
     * Unlocks a look or title that somebody pays for, for all characters of the account. For any thread.
     *
     * @param source where it comes from, such as {@code chronicle:marks}
     * @return true once it is stored, false if the account had it already. In that case and after an error, the payment
     * has to go back, except after an {@link UnknownOutcomeException}: then the account may have it
     */
    public @NotNull CompletableFuture<Boolean> unlock(@NotNull UUID account, @NotNull String id, @NotNull String source) {
        CosmeticDefinition definition = definitions.get(id);
        if (definition == null || !GRANT_SOURCE.matcher(source).matches()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unknown appearance or invalid grant source"));
        }
        if (definition.free()) {
            return CompletableFuture.completedFuture(false);
        }
        return database.unlock(account, id, source).thenApply(unlocked -> {
            sync(() -> {
                Player player = plugin.getServer().getPlayer(account);
                CosmeticData data = loaded.get(account);
                if (player != null && data != null && unlocked) {
                    change(player, data.with(id, source, true));
                } else if (player != null) {
                    load(account);
                }
            });
            return unlocked;
        });
    }

    /**
     * Account grants are source-specific. Call on the server thread. Stored shortly after, so use {@link #unlock} for
     * anything that was paid for.
     *
     * @return false if the account already has it from this source. For players who are offline this is always true
     */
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
        Player player = plugin.getServer().getPlayer(account);
        CosmeticData data = loaded.get(account);
        if (data != null && grant == data.sources(cosmeticId).contains(source)) {
            return false;
        }
        if (player != null && data != null) {
            change(player, data.with(cosmeticId, source, grant));
        }
        database.changeGrant(account, cosmeticId, source, grant).whenComplete((stored, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Not stored: " + (grant ? "grant " : "revoke ") + cosmeticId + " from " + source + " for " + account, error);
            } else if (data == null) {
                sync(() -> {
                    if (plugin.getServer().getPlayer(account) != null) {
                        load(account);
                    }
                });
            }
        });
        return true;
    }

    void preview(Player player, String id, int page) throws IOException {
        CosmeticDefinition definition = definitions.get(id);
        HCharacter character = currentCharacter(player);
        var held = handle(player).getMainHandItem();
        if (character == null || character.isInCastMode()) {
            player.sendMessage(message(player, "character_required"));
        } else if (definition == null || definition.type() == Type.LOOK && !definition.supports(held)) {
            player.sendMessage(message(player, "incompatible"));
        } else {
            boolean unlocked = data(player).owns(definition);
            Preview preview = new Preview(player, definition, character.getCharacterID(), unlocked, page);
            ItemStack back = new ItemStack(Material.ARROW);
            back.editMeta(meta -> meta.customName(message(player, "back")));
            preview.inventory.setItem(PREVIEW_BACK_SLOT, back);
            if (definition.type() == Type.TITLE) {
                preview.inventory.setItem(PREVIEW_APPLY_SLOT, icon(Material.NAME_TAG, readable(player, definition.name()),
                        List.of(Component.text(player.getName()).append(Component.space()).append(readable(player, definition.name())))));
            } else {
                preview.inventory.setItem(PREVIEW_ORIGINAL_SLOT, CraftItemStack.asBukkitCopy(held));
                preview.inventory.setItem(PREVIEW_APPLY_SLOT, CraftItemStack.asBukkitCopy(definition.render(held)));
            }
            drawOffer(player, preview);
            player.closeDialog();
            player.openInventory(preview.inventory);
            String hint = definition.type() == Type.TITLE ? "preview_title_" : "preview_";
            player.sendMessage(message(player, hint + (unlocked ? "unlocked" : definition.price() > 0 ? "for_sale" : "locked")));
        }
    }

    /** What it costs, or where it comes from. */
    private void drawOffer(Player player, Preview preview) {
        CosmeticDefinition definition = preview.definition;
        if (preview.unlocked) {
            return;
        }
        List<Component> ways = new ArrayList<>();
        if (definition.marks() > 0) {
            ways.add(message(player, "from_chronicle", Component.text(definition.marks())));
        }
        if (definition.originKey() != null) {
            ways.add(readable(player, Component.translatable(definition.originKey())));
        }
        if (definition.price() > 0) {
            preview.inventory.setItem(PREVIEW_OFFER_SLOT, icon(preview.confirming ? Material.LIME_DYE : Material.GOLD_INGOT,
                    message(player, preview.confirming ? "buy_confirm" : "buy", Component.text(definition.price())), ways));
        } else {
            preview.inventory.setItem(PREVIEW_OFFER_SLOT, icon(Material.PAPER, message(player, "locked_label"),
                    ways.isEmpty() ? List.of(message(player, "not_for_sale")) : ways));
        }
    }

    private static ItemStack icon(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.customName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            meta.lore(lore.stream().map(line -> line.colorIfAbsent(NamedTextColor.GRAY)
                    .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
        });
        return item;
    }

    private enum Purchase {
        BOUGHT, OWNED, FUNDS
    }

    private void buy(Player player, CosmeticDefinition definition, int page) throws IOException {
        UUID account = player.getUniqueId();
        // A reload can have changed the price since the preview opened
        if (definitions.get(definition.id()) != definition || data(player).owns(definition)) {
            preview(player, definition.id(), page);
            return;
        }
        if (!Payments.isAvailable()) {
            player.sendMessage(message(player, "no_economy"));
            return;
        }
        if (!buying.add(account)) {
            return;
        }
        long price = definition.price();
        CompletableFuture<Purchase> purchase = Payments.withdraw(account, price, "Wardrobe: " + definition.id(), plugin.getLogger())
                .thenCompose(paid -> paid ? unlockPaid(account, definition.id(), price) : CompletableFuture.completedFuture(Purchase.FUNDS));
        String what = player.getName() + " (" + account + ") buys " + definition.id() + " from the wardrobe for " + price + " herone";
        plugin.getPendingTrades().add(() -> what, purchase, (result, error) -> {
            buying.remove(account);
            if (error != null) {
                boolean unknown = UnknownOutcomeException.is(error);
                plugin.getLogger().log(Level.SEVERE, (unknown ? "This may or may not have happened, so nothing was given back. " : "Failed: ") + what, error);
                player.sendMessage(message(player, unknown ? "buy_unknown" : "buy_failed"));
                return;
            }
            player.sendMessage(message(player, "buy_" + result.name().toLowerCase(Locale.ROOT), readable(player, definition.name())));
            if (result != Purchase.FUNDS && plugin.isEnabled() && player.isConnected()) {
                try {
                    preview(player, definition.id(), page);
                } catch (IOException exception) {
                    reportFailure(player, exception);
                }
            }
        });
    }

    private CompletableFuture<Purchase> unlockPaid(UUID account, String id, long price) {
        CompletableFuture<Boolean> unlocked = unlock(account, id, BOUGHT);
        return unlocked.handle((isNew, error) -> error == null ? isNew : UnknownOutcomeException.is(error))
                .thenCompose(spent -> spent ? unlocked : refund(account, price, id).thenCompose(paid -> unlocked))
                .thenApply(isNew -> isNew ? Purchase.BOUGHT : Purchase.OWNED);
    }

    private CompletableFuture<Boolean> refund(UUID account, long price, String id) {
        String reason = "Wardrobe refund: " + id;
        if (plugin.getAuctionHouseManager() != null) {
            return plugin.getAuctionHouseManager().pay(account, price, reason);
        }
        return Payments.deposit(account, price, reason, plugin.getLogger()).thenApply(paid -> {
            if (!paid) {
                plugin.getLogger().severe(account + " did not get " + price + " herone back (" + reason + ")");
            }
            return paid;
        });
    }

    void apply(Player player, String id, UUID expectedCharacter) throws IOException {
        HCharacter character = currentCharacter(player);
        if (character == null || character.isInCastMode()
                || (expectedCharacter != null && !expectedCharacter.equals(character.getCharacterID()))) {
            player.sendMessage(message(player, "character_required"));
            return;
        }
        CosmeticDefinition definition = definitions.get(id);
        if (definition == null || definition.type() == Type.LOOK && !definition.supports(handle(player).getMainHandItem())) {
            player.sendMessage(message(player, "incompatible"));
            return;
        }
        if (!data(player).owns(definition)) {
            player.sendMessage(message(player, "locked"));
            return;
        }
        wear(player, character, definition.type(), id);
        player.sendMessage(message(player, "applied", readable(player, definition.name())));
    }

    void reset(Player player, Type type) throws IOException {
        HCharacter character = currentCharacter(player);
        if (character == null) {
            player.sendMessage(message(player, "character_required"));
            return;
        }
        wear(player, character, type, null);
        player.sendMessage(message(player, type == Type.TITLE ? "title_removed" : "reset"));
    }

    private void wear(Player player, HCharacter character, Type type, String id) throws IOException {
        UUID account = player.getUniqueId();
        change(player, data(player).wearing(character.getCharacterID(), slot(type), id));
        database.wear(account, character.getCharacterID(), slot(type), id).whenComplete((stored, error) -> {
            if (error != null) {
                sync(() -> {
                    reportFailure(player, new IOException("Could not store what the character wears", error));
                    load(account);
                });
            }
        });
    }

    private static String slot(Type type) {
        return type == Type.TITLE ? CosmeticDatabase.TITLE : CosmeticDatabase.MAIN_HAND;
    }

    private HCharacter currentCharacter(Player player) {
        return Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
    }

    private void refresh(Player player, CosmeticData data) {
        HCharacter character = currentCharacter(player);
        CosmeticDefinition title = character == null ? null : worn(data, character, Type.TITLE);
        if (title == null) {
            titles.remove(player.getUniqueId());
        } else {
            titles.put(player.getUniqueId(), title.name());
        }
        CosmeticDefinition selected = null;
        if (character != null && player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR) {
            selected = worn(data, character, Type.LOOK);
        }
        int entityId = player.getEntityId();
        CosmeticDefinition previous = selected == null ? active.remove(entityId) : active.put(entityId, selected);
        if (previous != null || selected != null) {
            sendAppearance(player);
        }
    }

    private @Nullable CosmeticDefinition worn(CosmeticData data, HCharacter character, Type type) {
        String id = data.worn(character.getCharacterID(), slot(type));
        CosmeticDefinition definition = id == null ? null : definitions.get(id);
        return definition != null && definition.type() == type && data.owns(definition) ? definition : null;
    }

    private void refresh(Player player) {
        CosmeticData data = loaded.get(player.getUniqueId());
        if (data != null) {
            refresh(player, data);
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
        load(player.getUniqueId());
    }

    private void disconnect(Player player) {
        active.remove(player.getEntityId());
        loaded.remove(player.getUniqueId());
        titles.remove(player.getUniqueId());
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
        boolean buy = !preview.unlocked && preview.definition.price() > 0 && event.getRawSlot() == PREVIEW_OFFER_SLOT;
        if (!event.isLeftClick() || (!apply && !buy && event.getRawSlot() != PREVIEW_BACK_SLOT)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder(false) != preview) {
                return;
            }
            if (buy && !preview.confirming) {
                preview.confirming = true;
                drawOffer(player, preview);
                return;
            }
            player.closeInventory();
            try {
                if (buy) {
                    buy(player, preview.definition, preview.page);
                    return;
                }
                if (apply) {
                    apply(player, preview.definition.id(), preview.character);
                }
                view.show(player, preview.definition.type(), preview.page);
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
            if (section == null) {
                invalid.accept(id + " must be a section.");
                continue;
            }
            String type = section.getString("type", "look");
            if (!type.equals("look") && !type.equals("title")) {
                invalid.accept(id + " type must be look or title.");
                continue;
            }
            boolean title = type.equals("title");
            Identifier model = title ? null : Identifier.tryParse(section.getString("model", ""));
            if (!COSMETIC_ID.matcher(id).matches() || !title && (model == null || section.getString("model", "").isBlank())) {
                invalid.accept(id + " must have a valid cosmetic ID and item model.");
                continue;
            }
            if (!title && (!(section.get("items") instanceof List<?> items) || items.isEmpty()
                    || items.stream().anyMatch(item -> !(item instanceof String key)
                            || !key.contains(":") || Identifier.tryParse(key) == null))) {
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
            if (invalidPrice(section, "price") || invalidPrice(section, "marks")) {
                invalid.accept(id + " price and marks must be whole numbers from 1 to " + Integer.MAX_VALUE + ".");
                continue;
            }
            boolean origin = section.contains("origin");
            if (origin && (section.getString("origin.en", "").isBlank() || section.getString("origin.de", "").isBlank())) {
                invalid.accept(id + " origin must have an English and a German text.");
                continue;
            }
            TextColor color = section.contains("color") ? color(section.getString("color", "")) : null;
            if (section.contains("color") && color == null) {
                invalid.accept(id + " color must be a color name or #rrggbb.");
                continue;
            }
            String nameKey = "hephaestus.cosmetic." + id;
            String originKey = origin ? nameKey + ".origin" : null;
            try {
                MessageFormat english = plain(section.getString("name.en"));
                MessageFormat german = plain(section.getString("name.de"));
                names.register(nameKey, Locale.US, english);
                names.register(nameKey, Locale.GERMANY, german);
                if (origin) {
                    names.register(originKey, Locale.US, plain(section.getString("origin.en")));
                    names.register(originKey, Locale.GERMANY, plain(section.getString("origin.de")));
                }
            } catch (IllegalArgumentException exception) {
                invalid.accept(id + " has an invalid translated text: " + exception.getMessage());
                continue;
            }
            result.put(id, new CosmeticDefinition(id, title ? Type.TITLE : Type.LOOK, nameKey, model, Set.copyOf(section.getStringList("items")),
                    section.getBoolean("unlocked-by-default"), section.getInt("price"), section.getInt("marks"), originKey, color));
        }
        return new Definitions(Collections.unmodifiableMap(result), names);
    }

    private static boolean invalidPrice(ConfigurationSection section, String key) {
        return section.contains(key) && (!section.isInt(key) || section.getInt(key) < 1);
    }

    /** The text as it is written, without a meaning for apostrophes and braces. */
    private static MessageFormat plain(String text) {
        return new MessageFormat(text.replace("'", "''").replace("{", "'{'").replace("}", "'}'"));
    }

    private static @Nullable TextColor color(String text) {
        return text.startsWith("#") ? TextColor.fromHexString(text) : NamedTextColor.NAMES.value(text.toLowerCase(Locale.ROOT));
    }

    private record Definitions(Map<String, CosmeticDefinition> entries, TranslationStore<MessageFormat> names) {}

    private final class Preview implements InventoryHolder {
        private final CosmeticDefinition definition;
        private final UUID character;
        private final boolean unlocked;
        private final Inventory inventory;
        private final int page;
        /** The next click on the price buys. */
        private boolean confirming;

        private Preview(Player player, CosmeticDefinition definition, UUID character, boolean unlocked, int page) {
            this.definition = definition;
            this.character = character;
            this.unlocked = unlocked;
            this.page = page;
            inventory = plugin.getServer().createInventory(this, 9,
                    message(player, "preview_title", readable(player, Component.translatable(definition.nameKey()))));
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }
}
