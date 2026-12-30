package de.erethon.hephaestus.testgear;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.events.PlayerChangedDisciplineEvent;
import de.erethon.hecate.events.PlayerChangedGearSetEvent;
import de.erethon.hecate.events.PlayerSelectedClassEvent;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/** Gives players complete equipment whenever their discipline or set changes, on servers where nobody earns it. */
final class DisciplineGear implements Listener {

    private final TestGear gear;
    private final TestGearSet set;

    DisciplineGear(TestGear gear, TestGearSet set) {
        this.gear = gear;
        this.set = set;
    }

    @EventHandler
    public void onStart(PlayerSelectedClassEvent event) {
        equip(event.getPlayer());
        event.getPlayer().getInventory().addItem(ItemStack.of(Material.BREAD, 8));
    }

    @EventHandler
    public void onChange(PlayerChangedDisciplineEvent event) {
        equip(event.getPlayer());
    }

    @EventHandler
    public void onSet(PlayerChangedGearSetEvent event) {
        equip(event.getPlayer());
    }

    /** Only tells the player if it does not work. */
    private void equip(Player player) {
        gear.give(player, player, set, Hecate.getInstance().getCombatProgression().gear(player), false);
    }
}
