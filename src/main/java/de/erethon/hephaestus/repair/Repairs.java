package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.Wear;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.utils.Carried;
import de.erethon.hephaestus.utils.CharacterInventory;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.rhea.Rhea;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/** Finds worn gear and makes it new for money. */
public final class Repairs {

    public static final String FILE = "repair.yml";

    private static final int STORAGE_SIZE = 36;
    private static final int OFF_HAND = 40;

    private final Hephaestus plugin;
    private RepairConfig config = RepairConfig.load(new YamlConfiguration());

    /**
     * @param slot     in the inventory of the player
     * @param used     whether it is worn or in a hand
     * @param wear     from 0 for new to 1 for worn out
     * @param material the ingot that makes it cheaper, or null
     */
    public record Worn(int slot, boolean used, ItemStack item, HItem kind, double wear, long price, long reducedPrice, String material, int ingots) {

        long price(boolean withMaterial) {
            return withMaterial && material != null ? reducedPrice : price;
        }
    }

    public Repairs(Hephaestus plugin) {
        this.plugin = plugin;
    }

    public RepairConfig config() {
        return config;
    }

    /** Keeps the old rules if the file is not valid. */
    public void reload() {
        File file = new File(plugin.getDataFolder(), FILE);
        if (!file.exists()) {
            plugin.saveResource(FILE, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not read " + FILE, exception);
            return;
        }
        List<String> problems = RepairConfig.validate(yaml);
        if (problems.isEmpty()) {
            config = RepairConfig.load(yaml);
        } else {
            problems.forEach(problem -> plugin.getLogger().severe(FILE + ": " + problem));
        }
    }

    public void open(Player player) {
        if (!CharacterInventory.isReal(player)) {
            player.sendMessage(MenuStyle.message(player, "menu.not_own_items").color(MenuStyle.BAD_COLOR));
        } else if (Rhea.isPainted(player)) {
            new RepairMenu(plugin, player).open();
        } else {
            new RepairForm(plugin, player).open();
        }
    }

    /** Everything a player carries that can be repaired, first what is in use. */
    List<Worn> find(Player player) {
        PlayerInventory inventory = player.getInventory();
        List<Worn> found = new ArrayList<>();
        for (int slot = OFF_HAND; slot >= STORAGE_SIZE; slot--) {
            add(found, inventory, slot, true);
        }
        add(found, inventory, inventory.getHeldItemSlot(), true);
        for (int slot = 0; slot < STORAGE_SIZE; slot++) {
            if (slot != inventory.getHeldItemSlot()) {
                add(found, inventory, slot, false);
            }
        }
        return found;
    }

    private void add(List<Worn> found, PlayerInventory inventory, int slot, boolean used) {
        ItemStack item = inventory.getItem(slot);
        HItem kind = item == null ? null : Hephaestus.getItem(item);
        if (!Wear.isGear(kind)) {
            return;
        }
        net.minecraft.world.item.ItemStack stack = CraftItemStack.unwrap(item);
        double wear = Wear.share(stack);
        if (wear <= 0) {
            return;
        }
        HItemStack data = HItemStack.read(kind, stack);
        int level = data.getItemLevel();
        int ingots = config.ingots(wear);
        String material = ingots == 0 || config.discount() == 0 ? null : plugin.getRefining().config().material(level);
        found.add(new Worn(slot, used, item.clone(), kind, wear, config.price(level, data.getRarity(), wear, false),
                config.price(level, data.getRarity(), wear, true), material, ingots));
    }

    static long price(List<Worn> gear, boolean withMaterial) {
        return gear.stream().mapToLong(worn -> worn.price(withMaterial)).sum();
    }

    /** The ingots for all of it together. */
    static Map<String, Integer> materials(List<Worn> gear) {
        Map<String, Integer> materials = new HashMap<>();
        gear.stream().filter(worn -> worn.material() != null).forEach(worn -> materials.merge(worn.material(), worn.ingots(), Integer::sum));
        return materials;
    }

    private static boolean unchanged(Player player, List<Worn> gear) {
        return gear.stream().allMatch(worn -> worn.item().equals(player.getInventory().getItem(worn.slot())));
    }

    /** Takes the money. Pass the result on to {@link #finish}. */
    CompletableFuture<Boolean> pay(Player player, List<Worn> gear, boolean withMaterial) {
        return Payments.withdraw(player.getUniqueId(), price(gear, withMaterial), "Gear repair", plugin.getLogger());
    }

    /** @return whether it makes sense to pay. Tells the player if not */
    boolean ready(Player player, List<Worn> gear, boolean withMaterial) {
        if (gear.isEmpty()) {
            return refuse(player, "nothing");
        }
        if (!Payments.isAvailable()) {
            return refuse(player, "unavailable");
        }
        if (!CharacterInventory.isReal(player) || !unchanged(player, gear)) {
            return refuse(player, "changed");
        }
        if (withMaterial) {
            for (Map.Entry<String, Integer> material : materials(gear).entrySet()) {
                if (Carried.count(player, material.getKey()) < material.getValue()) {
                    return refuse(player, "missing", Component.text(material.getValue()), name(player, material.getKey()));
                }
            }
        }
        return true;
    }

    /** Repairs what was paid for, or gives the money back. */
    void finish(Player player, List<Worn> gear, boolean withMaterial, boolean paid) {
        long price = price(gear, withMaterial);
        if (!paid) {
            refuse(player, "no_money", Component.text(price));
            return;
        }
        if (!player.isConnected() || player.isDead() || !CharacterInventory.isReal(player) || !unchanged(player, gear)
                || withMaterial && !takeMaterials(player, gear)) {
            Payments.refund(plugin, player.getUniqueId(), price, "Gear repair refund");
            refuse(player, "returned");
            return;
        }
        for (Worn worn : gear) {
            ItemStack repaired = worn.item().clone();
            repaired.setData(DataComponentTypes.DAMAGE, 0);
            player.getInventory().setItem(worn.slot(), repaired);
        }
        CharacterInventory.save(player);
        player.sendMessage(text(player, "done", Component.text(gear.size()), Component.text(price)).color(MenuStyle.GOOD_COLOR));
        player.playSound(player.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 0.7f, 1f);
    }

    private static boolean takeMaterials(Player player, List<Worn> gear) {
        Map<String, Integer> materials = materials(gear);
        if (materials.entrySet().stream().anyMatch(material -> Carried.count(player, material.getKey()) < material.getValue())) {
            return false;
        }
        materials.forEach((id, amount) -> Carried.take(player, id, amount));
        return true;
    }

    private static boolean refuse(Player player, String key, Component... arguments) {
        player.sendMessage(text(player, key, arguments).color(MenuStyle.BAD_COLOR));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
        return false;
    }

    static Component text(Player player, String key, Component... arguments) {
        return MenuStyle.message(player, "repair." + key, arguments);
    }

    static Component name(Player player, String item) {
        return MenuStyle.message(player, "item." + item.replace(':', '.') + ".name");
    }

    /** What is left of the durability, in percent. */
    static Component left(Worn worn) {
        return Component.text((int) Math.floor((1 - worn.wear()) * 100));
    }
}
