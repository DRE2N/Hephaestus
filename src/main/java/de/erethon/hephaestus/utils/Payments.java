package de.erethon.hephaestus.utils;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.tyche.TychePlugin;
import de.erethon.tyche.exceptions.EconomyException;
import de.erethon.tyche.exceptions.InsufficientFundsException;
import de.erethon.tyche.models.OwnerType;
import org.bukkit.Bukkit;

import java.sql.SQLTransientConnectionException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Money on the accounts of players. A booking can be stored although its answer got lost, and Tyche cannot be asked
 * for it afterwards. So an error only counts as "not booked" if it is certain, everything else is an
 * {@link UnknownOutcomeException}. Works on any thread and never blocks.
 */
public final class Payments {

    private static final String CURRENCY = "herone";

    private Payments() {
    }

    public static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("Tyche");
    }

    /** @return whether the player paid. After an {@link UnknownOutcomeException} they get neither goods nor money */
    public static CompletableFuture<Boolean> withdraw(UUID player, long amount, String reason, Logger logger) {
        if (!isAvailable()) {
            return CompletableFuture.completedFuture(false);
        }
        return settle(TychePlugin.getEconomyService().withdraw(player, OwnerType.PLAYER, CURRENCY, amount, reason, player),
                amount + " herone from " + player + " (" + reason + ")", logger);
    }

    /** @return whether the player got the money. After an {@link UnknownOutcomeException} it must not be paid again */
    public static CompletableFuture<Boolean> deposit(UUID player, long amount, String reason, Logger logger) {
        if (!isAvailable()) {
            return CompletableFuture.completedFuture(false);
        }
        return settle(TychePlugin.getEconomyService().deposit(player, OwnerType.PLAYER, CURRENCY, amount, reason, player),
                amount + " herone to " + player + " (" + reason + ")", logger);
    }

    /** Gives money back for something that could not be done after all. Also works while the server stops. */
    public static void refund(Hephaestus plugin, UUID player, long amount, String reason) {
        if (amount <= 0) {
            return;
        }
        Supplier<String> what = () -> "refund of " + amount + " herone to " + player + " (" + reason + ")";
        plugin.getPendingTrades().add(what, deposit(player, amount, reason, plugin.getLogger()), (paid, error) -> {
            if (error != null || !paid) {
                plugin.getLogger().log(Level.SEVERE, "Could not give money back: " + what.get(), error);
            }
        });
    }

    static CompletableFuture<Boolean> settle(CompletableFuture<?> booking, String what, Logger logger) {
        return booking.handle((transaction, error) -> {
            if (error == null) {
                return true;
            }
            if (has(error, InsufficientFundsException.class)) {
                return false;
            }
            // Tyche refused, had no connection or no longer takes anything, so the database never got a commit
            if (has(error, EconomyException.class) || has(error, SQLTransientConnectionException.class) || has(error, RejectedExecutionException.class)) {
                logger.log(Level.WARNING, "Not booked: " + what, error);
                return false;
            }
            throw new UnknownOutcomeException("Nobody knows whether this was booked: " + what + ". It was if eco_transactions has it", error);
        });
    }

    private static boolean has(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
