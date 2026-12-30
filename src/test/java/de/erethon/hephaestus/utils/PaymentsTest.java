package de.erethon.hephaestus.utils;

import de.erethon.tyche.exceptions.EconomyException;
import de.erethon.tyche.exceptions.InsufficientFundsException;
import org.junit.jupiter.api.Test;

import java.net.SocketException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentsTest {

    private static boolean settle(CompletableFuture<?> booking) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return Payments.settle(booking, "5 herone", logger).join();
    }

    private static CompletableFuture<?> failed(Throwable error) {
        return CompletableFuture.failedFuture(new CompletionException(error));
    }

    @Test
    void aBookingWithAnAnswerCounts() {
        assertTrue(settle(CompletableFuture.completedFuture("transaction")));
    }

    @Test
    void errorsBeforeTheCommitMeanNotBooked() {
        assertFalse(settle(failed(new InsufficientFundsException(1, 5))));
        assertFalse(settle(failed(new EconomyException("no"))));
        assertFalse(settle(failed(new IllegalStateException(new SQLTransientConnectionException("pool is empty")))));
        assertFalse(settle(failed(new RejectedExecutionException())));
    }

    @Test
    void everyOtherErrorLeavesItOpen() {
        for (Throwable error : new Throwable[]{new SQLException("connection lost", "08006", new SocketException()), new IllegalStateException()}) {
            assertTrue(UnknownOutcomeException.is(assertThrows(CompletionException.class, () -> settle(failed(error)))));
        }
    }
}
