package de.erethon.hephaestus.repair;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.Wear;
import de.erethon.hephaestus.menu.MenuStyle;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.Sound;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Gear wears out by our own rules and never breaks. */
public final class WearListener implements Listener {

    private static final List<EquipmentSlot> USED = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.HAND, EquipmentSlot.OFF_HAND);
    /** Players hear about it once it is this far worn. */
    private static final double WARNING = 0.9;

    private final Hephaestus plugin;

    public WearListener(Hephaestus plugin) {
        this.plugin = plugin;
    }

    // After those who cancel it in matches and dungeons, before combat mode copies it to the real weapon
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onWear(PlayerItemDamageEvent event) {
        HItem item = Hephaestus.getItem(event.getItem());
        if (!Wear.isGear(item)) {
            return;
        }
        net.minecraft.world.item.ItemStack stack = CraftItemStack.unwrap(event.getItem());
        int most = stack.getMaxDamage();
        int before = stack.getDamageValue();
        RepairConfig config = plugin.getRepairs().config();
        int hits = item.getTags().contains("equipment.armor") ? config.armorHits() : config.weaponHits();
        int damage = Math.min(Wear.most(most) - before, Wear.perHit(most, hits, ThreadLocalRandom.current().nextDouble()));
        if (damage <= 0) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(damage);
        tell(event.getPlayer(), item, most, before, before + damage);
    }

    private static void tell(Player player, HItem item, int most, int before, int after) {
        int wornOut = Wear.most(most);
        String key = before < wornOut && after >= wornOut ? "worn_out_now"
                : before < wornOut * WARNING && after >= wornOut * WARNING ? "almost_worn_out" : null;
        if (key == null) {
            return;
        }
        player.sendMessage(Repairs.text(player, key, Repairs.name(player, item.getKey().toString())).color(MenuStyle.BAD_COLOR));
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.7f, 0.8f);
    }

    // After Hecate decided what the player keeps, and left combat mode for what drops
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    private void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        double share = plugin.getRepairs().config().death();
        if (share <= 0 || character == null || !character.shouldSaveInventory()
                || Hecate.getInstance().getArenaManager().isInMatch(player.getUniqueId())) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        for (EquipmentSlot slot : USED) {
            ItemStack item = inventory.getItem(slot);
            HItem kind = Hephaestus.getItem(item);
            net.minecraft.world.item.ItemStack stack = CraftItemStack.unwrap(item);
            if (!Wear.isGear(kind) || !stack.isDamageableItem()) {
                continue;
            }
            int most = Wear.most(stack.getMaxDamage());
            int before = stack.getDamageValue();
            int after = Math.max(before, Math.min(most, before + (int) Math.ceil(most * share)));
            ItemStack worn = item.clone();
            worn.setData(DataComponentTypes.DAMAGE, after);
            if (!event.getKeepInventory()) {
                if (event.getDrops().remove(item)) {
                    event.getDrops().add(worn);
                }
            } else if (!character.isInCastMode() || slot != EquipmentSlot.HAND && slot != EquipmentSlot.OFF_HAND) {
                inventory.setItem(slot, worn);
            } else if (slot == EquipmentSlot.HAND) {
                // The hand only holds a copy
                character.setWeaponDamage(after);
            }
            tell(player, kind, stack.getMaxDamage(), before, after);
        }
    }
}
