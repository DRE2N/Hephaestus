package de.erethon.hephaestus.menu;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Trades whose items or money are on the way. Their last step has to run even if the server stops in between, or the
 * player loses what they paid for.
 */
public final class PendingTrades {

    private final Logger logger;
    private final Predicate<Runnable> mainThread;
    private final Set<Trade<?>> open = ConcurrentHashMap.newKeySet();

    /** @param mainThread runs something on the main thread later, or returns false if the server no longer does that */
    public PendingTrades(Logger logger, Predicate<Runnable> mainThread) {
        this.logger = logger;
        this.mainThread = mainThread;
    }

    /**
     * @param what who trades what for how much, for the log if the server stops too early
     * @param last called exactly once on the main thread, with the result or the error
     */
    public <T> void add(Supplier<String> what, CompletableFuture<T> future, BiConsumer<T, Throwable> last) {
        Trade<T> trade = new Trade<>(what, future, last, new AtomicBoolean());
        open.add(trade);
        // If this is refused, finish() takes care of it
        future.whenComplete((value, error) -> mainThread.test(() -> finish(trade)));
    }

    /**
     * Waits for the open trades and does their last step, also for those that such a step adds. Call it on the main
     * thread while the server stops, when scheduled tasks no longer run. What had no result in time is logged.
     *
     * @return how many trades had no result in time
     */
    public int finish(long timeout, TimeUnit unit) {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        Set<Trade<?>> stuck = new HashSet<>();
        for (Trade<?> trade; (trade = next(stuck)) != null; ) {
            try {
                trade.future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException | CancellationException e) {
                // The last step gets the error
            } catch (TimeoutException e) {
                stuck.add(trade);
                continue;
            }
            finish(trade);
        }
        for (Trade<?> trade : open) {
            logger.log(Level.SEVERE, "The server stopped before this had a result, so items or money may be missing: " + trade.what.get());
        }
        return open.size();
    }

    private Trade<?> next(Set<Trade<?>> stuck) {
        for (Trade<?> trade : open) {
            if (!stuck.contains(trade)) {
                return trade;
            }
        }
        return null;
    }

    private <T> void finish(Trade<T> trade) {
        if (!trade.done.compareAndSet(false, true)) {
            return;
        }
        open.remove(trade);
        T value = null;
        Throwable error = null;
        try {
            value = trade.future.join();
        } catch (RuntimeException e) {
            error = e;
        }
        try {
            trade.last.accept(value, error);
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "The last step failed: " + trade.what.get(), e);
        }
    }

    private record Trade<T>(Supplier<String> what, CompletableFuture<T> future, BiConsumer<T, Throwable> last, AtomicBoolean done) {
    }
}
