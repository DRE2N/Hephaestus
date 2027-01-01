package de.erethon.hephaestus.integration.qxl;

import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.common.QRegistries;
import de.erethon.questsxl.listener.TutorialListener;
import de.erethon.questsxl.player.QPlayer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

public final class HephaestusQXLIntegration {

    private HephaestusQXLIntegration() {
    }

    public static void register() {
        QuestsXL qxl = QuestsXL.get();
        qxl.registerComponent(QRegistries.ACTIONS, "open_shop", OpenShopAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "open_repair", OpenRepairAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "give_starter_weapon", GiveStarterWeaponAction::new);
    }

    /** Only call when QuestsXL is enabled. */
    public static boolean isOnTutorialIsland(Player player) {
        var location = player.getLocation();
        return location.getWorld() != null
                && TutorialListener.isInside(location.getWorld().getName(), location.getX(), location.getZ());
    }

    public static void updateCurrentJob(Player player, String jobId) {
        if (!Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            return;
        }
        try {
            QPlayer qPlayer = QPlayer.get(player);
            if (qPlayer == null) {
                return;
            }
            Method setter = QPlayer.class.getMethod("setCurrentJobId", String.class);
            setter.invoke(qPlayer, jobId);
        } catch (ReflectiveOperationException e) {
            Bukkit.getLogger().warning("Failed to update the QuestsXL job cache: " + e.getMessage());
        }
    }
}
