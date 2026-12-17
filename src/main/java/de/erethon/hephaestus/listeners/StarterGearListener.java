package de.erethon.hephaestus.listeners;

import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.events.PlayerSelectedClassEvent;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/** Every new character starts with the weapon of its first discipline in hand and a bit of food. */
public class StarterGearListener implements Listener {

    private static final String WEAPON_TAG = "weapon.";

    private final Hephaestus plugin;

    public StarterGearListener(Hephaestus plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClassSelected(PlayerSelectedClassEvent event) {
        Player player = event.getPlayer();
        ItemStack weapon = weapon(event.getHClass().getStarterTraitline());
        if (weapon != null) {
            ItemStack held = player.getInventory().getItem(0);
            player.getInventory().setItem(0, weapon);
            if (held != null && !held.isEmpty()) player.getInventory().addItem(held);
            player.getInventory().setHeldItemSlot(0);
        }
        player.getInventory().addItem(ItemStack.of(Material.BREAD, 8));
    }

    private ItemStack weapon(Traitline traitline) {
        if (traitline == null) return null;
        for (String tag : traitline.getWeaponTags()) {
            if (!tag.startsWith(WEAPON_TAG)) continue;
            HItem item = plugin.getLibrary().get("erethon:basic_" + tag.substring(WEAPON_TAG.length()));
            if (item != null) return item.createStack(1, 1).getBukkitStack();
        }
        plugin.getLogger().warning("No starter weapon found for discipline " + traitline.getName());
        return null;
    }
}
