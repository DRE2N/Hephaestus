package de.erethon.hephaestus.jobs;

import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.ThreadLocalRandom;

/** Lets other plugins change how quickly players work and learn in their job. May be asked from any thread. */
public final class JobBoosts {

    public interface Source {
        /** Factor on job experience, 1 for no change. */
        double experience(@NotNull Player player, @NotNull String jobId);

        /** Factor on crafting time, 1 for no change. */
        double craftingTime(@NotNull Player player, @NotNull String jobId);
    }

    private static volatile Source source;

    private JobBoosts() {
    }

    public static void setSource(@Nullable Source source) {
        JobBoosts.source = source;
    }

    /** Fractions are rounded up or down at random, so that small amounts profit from small bonuses as well. */
    static long experience(@Nullable Player player, @NotNull String jobId, long amount) {
        Source current = source;
        if (current == null || player == null || amount <= 0) {
            return amount;
        }
        double boosted = amount * Math.max(1, current.experience(player, jobId));
        return (long) (boosted + ThreadLocalRandom.current().nextDouble());
    }

    public static int craftingTime(@NotNull Player player, @NotNull String jobId, int ticks) {
        Source current = source;
        return current == null ? ticks : Math.max(1, (int) Math.ceil(ticks * Math.clamp(current.craftingTime(player, jobId), 0.1, 1)));
    }
}
