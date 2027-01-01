package de.erethon.hephaestus.integration.qxl;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.component.action.QBaseAction;
import org.bukkit.Bukkit;

@QLoadableDoc(
        value = "open_repair",
        description = "Opens the window where players repair their worn gear for money.",
        shortExample = "open_repair:",
        longExample = {
                "open_repair:"
        }
)
public class OpenRepairAction extends QBaseAction {

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) {
            return;
        }
        Hephaestus plugin = Hephaestus.INSTANCE;
        execute(quester, player -> Bukkit.getScheduler().runTask(plugin, () -> plugin.getRepairs().open(player.getPlayer())));
        onFinish(quester);
    }
}
