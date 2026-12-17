package de.erethon.hephaestus.jobs;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.DatabaseManager;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.progression.LevelUtil;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.integration.qxl.HephaestusQXLIntegration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

public class JobCharacterBridgeUtil {

    private static final Hecate hecate = Hecate.getInstance();
    private static final DatabaseManager databaseManager = hecate.getDatabaseManager();

    public static CompletableFuture<HJob> getCharacterJob(HCharacter character) {
        if (character == null) {
            return CompletableFuture.completedFuture(null);
        }

        JobManager jobManager = getJobManager();
        if (jobManager == null) {
            return CompletableFuture.completedFuture(null);
        }

        return jobManager.getCharacterJob(character.getCharacterID());
    }

    public static HCharacter getCharacter(Player player) {
        return databaseManager.getCurrentCharacter(player);
    }

    public static CompletableFuture<Integer> getJobLevel(CharacterJob characterJob) {
        if (characterJob == null) {
            return CompletableFuture.completedFuture(-1);
        }
        return LevelUtil.getJobLevel((characterJob.character()));
    }

    /** Grants experience for work done, including bonuses. @return the amount that was granted */
    public static long grantJobExperience(CharacterJob characterJob, long amount) {
        if (characterJob == null) {
            return 0;
        }
        long boosted = JobBoosts.experience(characterJob.character().getPlayer(), characterJob.job().getId(), amount);
        LevelUtil.giveJobXp(characterJob.character(), boosted);
        Hints.show(characterJob.character().getPlayer(), Hint.JOB);
        return boosted;
    }

    public static CompletableFuture<Boolean> setCharacterJob(Player player, String jobId) {
        HCharacter character = getCharacter(player);
        if (character == null) {
            return CompletableFuture.completedFuture(false);
        }

        JobManager jobManager = getJobManager();
        if (jobManager == null) {
            return CompletableFuture.completedFuture(false);
        }

        return jobManager.setCharacterJob(character.getCharacterID(), jobId)
                .thenCompose(success -> updateQuestsXLJobCache(player, success ? jobId : null, success));
    }

    public static CompletableFuture<Boolean> removeCharacterJob(Player player) {
        HCharacter character = getCharacter(player);
        if (character == null) {
            return CompletableFuture.completedFuture(false);
        }

        JobManager jobManager = getJobManager();
        if (jobManager == null) {
            return CompletableFuture.completedFuture(false);
        }

        return jobManager.removeCharacterJob(character.getCharacterID())
                .thenCompose(success -> updateQuestsXLJobCache(player, null, success));
    }

    public static CompletableFuture<CharacterJob> getCharacterJobRecord(Player player) {
        HCharacter character = getCharacter(player);
        if (character == null) {
            return CompletableFuture.completedFuture(null);
        }

        return getCharacterJob(character).thenApply(job -> {
            if (job == null) {
                return null;
            }
            return new CharacterJob(character, job);
        });
    }

    private static JobManager getJobManager() {
        return Hephaestus.INSTANCE.getJobManager();
    }

    private static CompletableFuture<Boolean> updateQuestsXLJobCache(Player player, String jobId, boolean success) {
        if (!success || !Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            return CompletableFuture.completedFuture(success);
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(Hephaestus.INSTANCE, () -> {
            try {
                HephaestusQXLIntegration.updateCurrentJob(player, jobId);
                result.complete(true);
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        });
        return result;
    }
}
