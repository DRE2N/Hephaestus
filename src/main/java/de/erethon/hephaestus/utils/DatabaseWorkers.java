package de.erethon.hephaestus.utils;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The threads that talk to the database. Before the server stops they finish what they have. */
public final class DatabaseWorkers extends ThreadPoolExecutor {

    private static final long SHUTDOWN_SECONDS = 15;

    private final Object idle = new Object();
    private int unfinished; // Guarded by idle

    public DatabaseWorkers(String name, int threads) {
        this(name, threads, new AtomicInteger());
    }

    private DatabaseWorkers(String name, int threads, AtomicInteger count) {
        // The queue has no limit, so the pool never starts more than its core threads
        super(threads, threads, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                task -> new Thread(task, "Hephaestus " + name + " database " + count.incrementAndGet()));
        allowCoreThreadTimeOut(true);
    }

    @Override
    public void execute(Runnable task) {
        synchronized (idle) {
            unfinished++;
        }
        try {
            super.execute(() -> {
                try {
                    task.run();
                } finally {
                    done();
                }
            });
        } catch (RuntimeException rejected) {
            done();
            throw rejected;
        }
    }

    private void done() {
        synchronized (idle) {
            if (--unfinished == 0) {
                idle.notifyAll();
            }
        }
    }

    /**
     * Waits until nothing is left to do, including work that finished work asked for.
     *
     * @return how many tasks are still unfinished after that time
     */
    public int awaitIdle(long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        synchronized (idle) {
            while (unfinished > 0) {
                long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (left <= 0) {
                    break;
                }
                idle.wait(left);
            }
            return unfinished;
        }
    }

    /**
     * Finishes the work and closes the connections. Blocks, for the end of the server.
     *
     * @param workers the threads of a database manager
     * @param dataSource its connections, closed here because Bedrock's own method logs through the plugin instance that
     *                   all plugins share, which is gone once one of them is disabled
     */
    public static void close(DatabaseWorkers workers, Object dataSource, Logger logger) {
        try {
            int lost = workers.awaitIdle(SHUTDOWN_SECONDS, TimeUnit.SECONDS);
            if (lost > 0) {
                logger.log(Level.SEVERE, lost + " database tasks did not finish within " + SHUTDOWN_SECONDS + " seconds and are lost");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        workers.shutdown();
        if (dataSource instanceof AutoCloseable pool) {
            try {
                pool.close();
            } catch (Exception e) {
                logger.log(Level.WARNING, "Could not close the database connections", e);
            }
        }
    }
}
