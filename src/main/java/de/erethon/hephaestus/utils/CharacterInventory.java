package de.erethon.hephaestus.utils;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.DatabaseManager;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.data.HPlayer;
import org.bukkit.entity.Player;

/**
 * What a player carries, as far as it belongs to their character. Main thread only.
 */
public final class CharacterInventory {

    private CharacterInventory() {
    }

    /**
     * Whether the items in the inventory are the real ones. Combat mode puts copies of the weapon and the skills
     * into the hotbar and arenas lend whole inventories. Whoever sells or changes one of those still has the original.
     */
    public static boolean isReal(Player player) {
        DatabaseManager characters = Hecate.getInstance().getDatabaseManager();
        HCharacter character = characters.getCurrentCharacter(player);
        return character == null || !character.isInCastMode() && character.shouldSaveInventory();
    }

    /**
     * Saves the character right after items were traded for something that is stored at once, like an offer or money.
     * Otherwise a crash before the next regular save would bring the items back, or lose the ones that were paid for.
     * The inventory is read before this returns, Hecate packs and writes it on its own threads.
     */
    public static void save(Player player) {
        DatabaseManager characters = Hecate.getInstance().getDatabaseManager();
        HPlayer owner = characters.getHPlayer(player);
        HCharacter character = characters.getCurrentCharacter(player);
        // Players who left were saved by Hecate, those in the lobby carry its items
        if (owner != null && character != null && player.isConnected() && !owner.isInCharacterLobby() && !owner.isSelectingCharacter()) {
            character.saveCharacterPlayerData(false);
        }
    }
}
