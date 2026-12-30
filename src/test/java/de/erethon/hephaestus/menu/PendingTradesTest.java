package de.erethon.hephaestus.menu;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingTradesTest {

    private final List<Runnable> scheduled = new ArrayList<>();
    private final List<Object> results = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private boolean running = true;
    private final PendingTrades trades = new PendingTrades(recorder(), task -> running && scheduled.add(task));

    @Test
    void theLastStepWaitsForTheMainThread() {
        CompletableFuture<String> future = new CompletableFuture<>();
        add(future);
        future.complete("sold");
        assertEquals(List.of(), results);
        scheduled.forEach(Runnable::run);
        assertEquals(List.of("sold"), results);
        assertEquals(0, trades.finish(0, TimeUnit.SECONDS));
        assertEquals(List.of("sold"), results);
    }

    @Test
    void tradesWhoseTaskNoLongerRunsAreFinishedOnce() {
        CompletableFuture<String> scheduledInVain = new CompletableFuture<>();
        add(scheduledInVain);
        scheduledInVain.complete("cancelled task");
        running = false;
        CompletableFuture<String> refused = new CompletableFuture<>();
        add(refused);
        refused.complete("refused task");
        assertEquals(0, trades.finish(1, TimeUnit.SECONDS));
        scheduled.forEach(Runnable::run);
        assertEquals(2, results.size());
        assertEquals(List.of("cancelled task", "refused task"), results.stream().sorted().toList());
    }

    @Test
    void waitsForTradesThatAreStillRunning() {
        running = false;
        add(CompletableFuture.supplyAsync(() -> "late", CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS)));
        assertEquals(0, trades.finish(10, TimeUnit.SECONDS));
        assertEquals(List.of("late"), results);
    }

    @Test
    void oneStuckOrBrokenTradeDoesNotStopTheOthers() {
        running = false;
        add(new CompletableFuture<>());
        trades.add(() -> "a broken trade", CompletableFuture.completedFuture("broken"), (value, error) -> {
            throw new IllegalStateException();
        });
        add(CompletableFuture.completedFuture("fine"));
        assertEquals(1, trades.finish(20, TimeUnit.MILLISECONDS));
        assertEquals(List.of("fine"), results);
    }

    @Test
    void errorsReachTheLastStep() {
        running = false;
        add(CompletableFuture.failedFuture(new IllegalStateException()));
        trades.finish(1, TimeUnit.SECONDS);
        assertInstanceOf(Throwable.class, results.getFirst());
    }

    private void add(CompletableFuture<String> future) {
        trades.add(() -> "Fyr sells 3 swords for 40", future, (value, error) -> results.add(error == null ? value : error));
    }

    @Test
    void tradesWithoutAResultAreLoggedWithWhatIsAtStake() {
        running = false;
        add(new CompletableFuture<>());
        trades.finish(20, TimeUnit.MILLISECONDS);
        assertEquals(1, logged.size());
        assertTrue(logged.getFirst().endsWith("Fyr sells 3 swords for 40"));
        assertEquals(List.of(), results);
    }

    @Test
    void waitsForWhatALastStepStarts() {
        running = false;
        trades.add(() -> "a sale that failed", CompletableFuture.completedFuture("failed"), (value, error) ->
                add(CompletableFuture.supplyAsync(() -> "kept", CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS))));
        assertEquals(0, trades.finish(10, TimeUnit.SECONDS));
        assertEquals(List.of("kept"), results);
        assertEquals(List.of(), logged);
    }

    private Logger recorder() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                logged.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return logger;
    }
}
