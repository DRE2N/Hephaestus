package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.Hephaestus;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.persistence.PersistentDataType;

/** A block where players repair their gear. Any block that can store data can be one, like a barrel or a decorated pot. */
public final class RepairStation {

    private RepairStation() {
    }

    private static NamespacedKey key() {
        return new NamespacedKey(Hephaestus.INSTANCE, "repair_station");
    }

    public static boolean isStation(Block block) {
        return block.getState(false) instanceof TileState state && state.getPersistentDataContainer().has(key());
    }

    /** @return false if the block cannot store data */
    public static boolean set(Block block, boolean station) {
        if (!(block.getState() instanceof TileState state)) {
            return false;
        }
        if (station) {
            state.getPersistentDataContainer().set(key(), PersistentDataType.BYTE, (byte) 1);
        } else {
            state.getPersistentDataContainer().remove(key());
        }
        state.update();
        return true;
    }
}
