package de.erethon.hephaestus.utils;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseWorkersTest {

    @Test
    void closingFinishesQueuedWorkAndWhatItAskedFor() {
        DatabaseWorkers workers = new DatabaseWorkers("test", 1);
        AtomicInteger written = new AtomicInteger();
        for (int i = 0; i < 20; i++) {
            CompletableFuture.runAsync(() -> pause(2), workers).thenCompose(done -> CompletableFuture.runAsync(written::incrementAndGet, workers));
        }
        AtomicBoolean closed = new AtomicBoolean();
        DatabaseWorkers.close(workers, (AutoCloseable) () -> closed.set(written.get() == 20), Logger.getAnonymousLogger());
        assertEquals(20, written.get());
        assertTrue(closed.get(), "the connections are closed after the last write");
        assertTrue(workers.isShutdown());
    }

    @Test
    void waitingEndsWhenTheDatabaseHangs() throws InterruptedException {
        DatabaseWorkers workers = new DatabaseWorkers("test", 1);
        CountDownLatch answer = new CountDownLatch(1);
        workers.execute(() -> {
            try {
                answer.await();
            } catch (InterruptedException ignored) {
            }
        });
        assertEquals(1, workers.awaitIdle(20, TimeUnit.MILLISECONDS));
        answer.countDown();
        assertEquals(0, workers.awaitIdle(5, TimeUnit.SECONDS));
        workers.shutdown();
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
