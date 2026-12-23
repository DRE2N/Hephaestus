package de.erethon.hephaestus.listeners;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.events.PlayerSelectedClassEvent;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.integration.qxl.HephaestusQXLIntegration;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/**
 * Every new character starts with the weapon of its first discipline in hand and a bit of food.
 * A first character on the tutorial island gets the weapon from the tutorial instead, so handing
 * it over can be a moment of its own there.
 */
public class StarterGearListener implements Listener {

    private static final String WEAPON_TAG = "weapon.";

    private final Hephaestus plugin;

    public StarterGearListener(Hephaestus plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClassSelected(PlayerSelectedClassEvent event) {
        Player player = event.getPlayer();
        if (!receivesWeaponInTutorial(player)) {
            giveWeapon(plugin, player, event.getHClass().getStarterTraitline());
        }
        player.getInventory().addItem(ItemStack.of(Material.BREAD, 8));
    }

    private static boolean receivesWeaponInTutorial(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) return false;
        Hecate hecate = Hecate.getInstance();
        if (hecate == null || hecate.getHintManager().isTutorialDone(player.getUniqueId())) return false;
        return HephaestusQXLIntegration.isOnTutorialIsland(player);
    }

    /**
     * Puts the starter weapon of the discipline into the first hotbar slot, unless the player already
     * carries it. Returns whether a weapon was handed over.
     */
    public static boolean giveWeapon(Hephaestus plugin, Player player, Traitline traitline) {
        HItem weapon = weapon(plugin, traitline);
        if (weapon == null || carries(plugin, player, weapon)) return false;
        ItemStack held = player.getInventory().getItem(0);
        player.getInventory().setItem(0, weapon.createStack(1, 1).getBukkitStack());
        if (held != null && !held.isEmpty()) player.getInventory().addItem(held);
        player.getInventory().setHeldItemSlot(0);
        return true;
    }

    private static boolean carries(Hephaestus plugin, Player player, HItem weapon) {
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || stack.isEmpty()) continue;
            HItemStack hStack = plugin.getLibrary().get(stack);
            if (hStack != null && hStack.getItem() == weapon) return true;
        }
        return false;
    }

    private static HItem weapon(Hephaestus plugin, Traitline traitline) {
        if (traitline == null) return null;
        for (String tag : traitline.getWeaponTags()) {
            if (!tag.startsWith(WEAPON_TAG)) continue;
            HItem item = plugin.getLibrary().get("erethon:basic_" + tag.substring(WEAPON_TAG.length()));
            if (item != null) return item;
        }
        plugin.getLogger().warning("No starter weapon found for discipline " + traitline.getName());
        return null;
    }
}
