package de.erethon.hephaestus.supplies;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.events.MaterialPouchEvent;
import de.erethon.hecate.events.PlayerSelectedCharacterEvent;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.menu.MenuStyle;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Food, potions and coatings with a bonus, and the pouches for characters at the highest level. The time only runs while the character is played. */
public final class Supplies implements Listener {

    private static final String MODIFIER_PREFIX = "supplies/";
    private static final long SAVE_TICKS = 1200;

    private record Active(String item, ItemBonus bonus, long until) {
    }

    private final Hephaestus plugin;
    private final NamespacedKey storageKey;
    private final NamespacedKey characterKey;
    private final Map<UUID, Map<ItemBonus.Kind, Active>> active = new HashMap<>();

    public Supplies(Hephaestus plugin) {
        this.plugin = plugin;
        storageKey = new NamespacedKey(plugin, "supplies");
        characterKey = new NamespacedKey(plugin, "character");
    }

    public void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::expire, 20, 20);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::save), SAVE_TICKS, SAVE_TICKS);
        Bukkit.getOnlinePlayers().forEach(this::load);
    }

    public void close() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            save(player);
            for (ItemBonus.Kind kind : ItemBonus.Kind.values()) {
                removeStats(player, kind);
            }
        }
        active.clear();
    }

    /* Using items */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onConsume(PlayerItemConsumeEvent event) {
        HItem item = bonusItem(event.getItem());
        if (item != null) {
            use(event.getPlayer(), item);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    private void onInteract(PlayerInteractEvent event) {
        if (!event.getAction().isRightClick() || event.getHand() != EquipmentSlot.HAND || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        ItemStack stack = event.getItem();
        HItem item = stack == null ? null : bonusItem(stack);
        // Everything that is eaten or drunk works when the player is done with it
        if (item == null || stack.hasData(DataComponentTypes.CONSUMABLE) || character(event.getPlayer()) == null) {
            return;
        }
        event.setCancelled(true);
        use(event.getPlayer(), item);
        stack.subtract();
    }

    private static HItem bonusItem(ItemStack stack) {
        HItemStack data = Hephaestus.getStack(stack);
        return data == null || data.getItem() == null || data.getItem().getBonus() == null ? null : data.getItem();
    }

    private void use(Player player, HItem item) {
        if (character(player) == null) {
            return;
        }
        ItemBonus bonus = item.getBonus();
        active.computeIfAbsent(player.getUniqueId(), id -> new EnumMap<>(ItemBonus.Kind.class))
                .put(bonus.kind(), new Active(item.getKey().toString(), bonus, System.currentTimeMillis() + bonus.minutes() * 60_000L));
        applyStats(player, bonus);
        save(player);
        player.sendActionBar(text(player, "started", item, bonus.minutes()).color(MenuStyle.GOOD_COLOR));
        player.playSound(player.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 0.4f, 1.3f);
    }

    private static Component text(Player player, String key, HItem item, int minutes) {
        return MenuStyle.message(player, "supplies." + key,
                MenuStyle.message(player, "item." + item.getKey().toString().replace(':', '.') + ".name"), Component.text(minutes));
    }

    private void expire() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Map<ItemBonus.Kind, Active> bonuses = active.get(player.getUniqueId());
            if (bonuses == null) {
                continue;
            }
            for (Active bonus : List.copyOf(bonuses.values())) {
                if (bonus.until() > now) {
                    continue;
                }
                bonuses.remove(bonus.bonus().kind());
                removeStats(player, bonus.bonus().kind());
                save(player);
                HItem item = Hephaestus.getItem(bonus.item());
                if (item != null) {
                    player.sendActionBar(text(player, "ended", item, 0).color(MenuStyle.TEXT_COLOR));
                }
            }
        }
    }

    /* Stats */

    private void applyStats(Player player, ItemBonus bonus) {
        removeStats(player, bonus.kind());
        bonus.attributes().forEach((id, value) -> {
            NamespacedKey key = NamespacedKey.fromString(id);
            Attribute attribute = key == null ? null : Registry.ATTRIBUTE.get(key);
            AttributeInstance instance = attribute == null ? null : player.getAttribute(attribute);
            if (instance != null) {
                instance.addTransientModifier(new AttributeModifier(modifierKey(bonus.kind()), value,
                        AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
            }
        });
    }

    private void removeStats(Player player, ItemBonus.Kind kind) {
        for (Attribute attribute : Registry.ATTRIBUTE) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null) {
                instance.removeModifier(modifierKey(kind));
            }
        }
    }

    private NamespacedKey modifierKey(ItemBonus.Kind kind) {
        return new NamespacedKey(plugin, MODIFIER_PREFIX + kind.key());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onRespawn(PlayerRespawnEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                active.getOrDefault(event.getPlayer().getUniqueId(), Map.of()).values().forEach(bonus -> applyStats(event.getPlayer(), bonus.bonus()));
            }
        });
    }

    /* Characters */

    private static HCharacter character(Player player) {
        return Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onCharacterSelected(PlayerSelectedCharacterEvent event) {
        load(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onQuit(PlayerQuitEvent event) {
        save(event.getPlayer());
        active.remove(event.getPlayer().getUniqueId());
    }

    private void load(Player player) {
        active.remove(player.getUniqueId());
        for (ItemBonus.Kind kind : ItemBonus.Kind.values()) {
            removeStats(player, kind);
        }
        HCharacter character = character(player);
        PersistentDataContainer stored = player.getPersistentDataContainer().get(storageKey, PersistentDataType.TAG_CONTAINER);
        if (character == null || stored == null || !character.getCharacterID().toString().equals(stored.get(characterKey, PersistentDataType.STRING))) {
            return;
        }
        Map<ItemBonus.Kind, Active> bonuses = new EnumMap<>(ItemBonus.Kind.class);
        for (ItemBonus.Kind kind : ItemBonus.Kind.values()) {
            // Item and the milliseconds that are left
            String[] saved = stored.getOrDefault(new NamespacedKey(plugin, kind.key()), PersistentDataType.STRING, "").split(";");
            HItem item = saved.length == 2 ? Hephaestus.getItem(saved[0]) : null;
            if (item != null && item.getBonus() != null && item.getBonus().kind() == kind) {
                bonuses.put(kind, new Active(saved[0], item.getBonus(), System.currentTimeMillis() + Long.parseLong(saved[1])));
                applyStats(player, item.getBonus());
            }
        }
        active.put(player.getUniqueId(), bonuses);
    }

    private void save(Player player) {
        Map<ItemBonus.Kind, Active> bonuses = active.get(player.getUniqueId());
        HCharacter character = character(player);
        if (bonuses == null || character == null) {
            return;
        }
        PersistentDataContainer data = player.getPersistentDataContainer();
        PersistentDataContainer stored = data.getAdapterContext().newPersistentDataContainer();
        stored.set(characterKey, PersistentDataType.STRING, character.getCharacterID().toString());
        long now = System.currentTimeMillis();
        bonuses.forEach((kind, bonus) -> stored.set(new NamespacedKey(plugin, kind.key()), PersistentDataType.STRING,
                bonus.item() + ";" + Math.max(0, bonus.until() - now)));
        data.set(storageKey, PersistentDataType.TAG_CONTAINER, stored);
    }

    /* Pouches */

    @EventHandler
    private void onPouch(MaterialPouchEvent event) {
        for (int pouch = 0; pouch < event.getAmount(); pouch++) {
            event.getPouch().items().forEach(content -> {
                if (ThreadLocalRandom.current().nextDouble() >= content.chance()) {
                    return;
                }
                HItem item = Hephaestus.getItem(content.item());
                if (item == null) {
                    plugin.getLogger().warning("masteries.yml: the pouch contains " + content.item() + ", but there is no such item.");
                    return;
                }
                MenuStyle.give(event.getPlayer(), item.createStack(content.amount()).getBukkitStack());
            });
        }
        event.getPlayer().sendMessage(MenuStyle.message(event.getPlayer(), "supplies.pouch").color(MenuStyle.GOOD_COLOR));
    }
}
