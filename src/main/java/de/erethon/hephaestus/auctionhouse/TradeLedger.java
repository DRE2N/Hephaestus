package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.utils.UnknownOutcomeException;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Finds out whether a trade happened if the answer to its commit got lost. Whoever gives items or money back after
 * an error would otherwise double them. Every trade leaves its id in the same transaction, so a second look tells.
 */
final class TradeLedger {

    private static final int ATTEMPTS = 6;

    /** Runs something in one transaction, away from the main thread. */
    interface Database {
        <T> CompletableFuture<T> transaction(Function<AuctionHouseDao, T> change);
    }

    private final Database database;
    private final long retryMillis;

    TradeLedger(Database database, long retryMillis) {
        this.database = database;
        this.retryMillis = retryMillis;
    }

    /**
     * @return what the change returned. If this fails, nothing has changed and nothing will, except for an
     * {@link UnknownOutcomeException}.
     */
    <T> CompletableFuture<T> trade(Function<AuctionHouseDao, T> change) {
        UUID id = UUID.randomUUID();
        AtomicReference<Finished<T>> finished = new AtomicReference<>();
        return database.<T>transaction(dao -> {
            dao.recordTrade(id);
            T result = change.apply(dao);
            finished.set(new Finished<>(result));
            return result;
        }).handle((result, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(result);
            }
            // Without a commit the database takes everything back
            return finished.get() == null ? CompletableFuture.<T>failedFuture(error) : settle(id, finished.get(), error, 1);
        }).thenCompose(Function.identity());
    }

    /**
     * Like {@link #trade}, but does not give up at the first error. For things that already left their owner and have
     * nowhere else to go. Only repeats what certainly did not happen.
     */
    <T> CompletableFuture<T> keepTrying(Function<AuctionHouseDao, T> change) {
        return keepTrying(change, 1);
    }

    private <T> CompletableFuture<T> keepTrying(Function<AuctionHouseDao, T> change, int attempt) {
        return trade(change).handle((result, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(result);
            }
            return attempt >= ATTEMPTS || UnknownOutcomeException.is(error) ? CompletableFuture.<T>failedFuture(error)
                    : pause(attempt).thenCompose(waited -> keepTrying(change, attempt + 1));
        }).thenCompose(Function.identity());
    }

    private CompletableFuture<Void> pause(int attempt) {
        return CompletableFuture.runAsync(() -> {
        }, CompletableFuture.delayedExecutor(retryMillis * attempt, TimeUnit.MILLISECONDS));
    }

    private record Finished<T>(T result) {
    }

    private <T> CompletableFuture<T> settle(UUID id, Finished<T> finished, Throwable lost, int attempt) {
        return database.transaction(dao -> {
            // Waits for the trade if its transaction is still open, and keeps it from happening later
            dao.preventTrade(id);
            return dao.isTradeDone(id);
        }).handle((done, error) -> {
            if (error == null) {
                return done ? CompletableFuture.completedFuture(finished.result()) : CompletableFuture.<T>failedFuture(lost);
            }
            if (attempt >= ATTEMPTS) {
                return CompletableFuture.<T>failedFuture(new UnknownOutcomeException("Nobody knows whether trade " + id
                        + " happened. It did if ah_trades has it with done = true. Its result would be " + finished.result(), lost));
            }
            return pause(attempt).thenCompose(waited -> settle(id, finished, lost, attempt + 1));
        }).thenCompose(Function.identity());
    }
}
