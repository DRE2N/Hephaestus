package de.erethon.hephaestus.integration.qxl;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.listeners.StarterGearListener;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.component.action.QBaseAction;
import de.erethon.questsxl.player.QPlayer;
import org.bukkit.entity.Player;

@QLoadableDoc(
        value = "give_starter_weapon",
        description = "Hands the player the starter weapon of their current discipline and puts it in the first hotbar slot. "
                + "Does nothing if they already carry it, so it is safe to repeat.",
        shortExample = "give_starter_weapon:",
        longExample = {
                "give_starter_weapon:",
        }
)
public class GiveStarterWeaponAction extends QBaseAction {

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) {
            return;
        }
        execute(quester, this::give);
        onFinish(quester);
    }

    private void give(QPlayer qPlayer) {
        Player player = qPlayer.getPlayer();
        if (player == null) return;
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        if (character == null || character.getTraitline() == null) return;
        StarterGearListener.giveWeapon(Hephaestus.INSTANCE, player, character.getTraitline());
    }
}
