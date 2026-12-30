package de.erethon.hephaestus.auctionhouse;

import de.erethon.hephaestus.utils.UnknownOutcomeException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradeLedgerTest {

    private enum Fault {
        NONE, NO_CONNECTION, COMMIT_LOST, ANSWER_LOST
    }

    /** Keeps what was committed, and fails in the ways a connection can. */
    private static class FakeDatabase implements TradeLedger.Database {

        private Map<UUID, Boolean> trades = new HashMap<>();
        private int listed;
        private int working;
        private Map<UUID, Boolean> changing;
        private final Deque<Fault> faults = new ArrayDeque<>();
        private Fault always = Fault.NONE;

        private final AuctionHouseDao dao = (AuctionHouseDao) Proxy.newProxyInstance(AuctionHouseDao.class.getClassLoader(),
                new Class[]{AuctionHouseDao.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "recordTrade" -> {
                        assertFalse(changing.containsKey((UUID) arguments[0]));
                        changing.put((UUID) arguments[0], true);
                        yield null;
                    }
                    case "preventTrade" -> {
                        changing.putIfAbsent((UUID) arguments[0], false);
                        yield null;
                    }
                    case "isTradeDone" -> changing.get((UUID) arguments[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        @Override
        public <T> CompletableFuture<T> transaction(Function<AuctionHouseDao, T> change) {
            Fault fault = faults.isEmpty() ? always : faults.poll();
            if (fault == Fault.NO_CONNECTION) {
                return CompletableFuture.failedFuture(new IllegalStateException("no connection"));
            }
            changing = new HashMap<>(trades);
            working = listed;
            T result;
            try {
                result = change.apply(dao);
            } catch (RuntimeException e) {
                return CompletableFuture.failedFuture(e);
            }
            if (fault != Fault.COMMIT_LOST) {
                trades = changing;
                listed = working;
            }
            return fault == Fault.NONE ? CompletableFuture.completedFuture(result)
                    : CompletableFuture.failedFuture(new IllegalStateException("connection lost"));
        }
    }

    private final FakeDatabase database = new FakeDatabase();
    private final TradeLedger ledger = new TradeLedger(database, 1);

    private String sell() {
        return ledger.trade(dao -> {
            database.working++;
            return "listed";
        }).join();
    }

    @Test
    void anOrdinaryTradeHappensOnce() {
        assertEquals("listed", sell());
        assertEquals(1, database.listed);
    }

    @Test
    void aTradeWhoseAnswerGotLostStillCounts() {
        database.faults.add(Fault.ANSWER_LOST);
        assertEquals("listed", sell());
        assertEquals(1, database.listed);
    }

    @Test
    void aTradeThatNeverArrivedFails() {
        database.faults.add(Fault.COMMIT_LOST);
        assertFalse(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::sell)));
        assertEquals(0, database.listed);
        // Even if it arrives late, the id is taken
        assertEquals(1, database.trades.size());
        assertFalse(database.trades.values().iterator().next());
    }

    @Test
    void lostAnswersWhileLookingDoNotChangeTheResult() {
        database.faults.add(Fault.ANSWER_LOST);
        database.faults.add(Fault.NO_CONNECTION);
        database.faults.add(Fault.ANSWER_LOST);
        assertEquals("listed", sell());

        database.faults.add(Fault.COMMIT_LOST);
        database.faults.add(Fault.ANSWER_LOST);
        assertFalse(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::sell)));
        assertEquals(1, database.listed);
    }

    @Test
    void errorsBeforeTheCommitAreCertain() {
        database.always = Fault.NO_CONNECTION;
        assertFalse(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::sell)));
        database.always = Fault.NONE;
        CompletableFuture<Object> broken = ledger.trade(dao -> {
            throw new IllegalArgumentException();
        });
        assertFalse(UnknownOutcomeException.is(assertThrows(CompletionException.class, broken::join)));
        assertTrue(database.trades.isEmpty());
    }

    @Test
    void withoutADatabaseTheOutcomeStaysUnknown() {
        database.faults.add(Fault.ANSWER_LOST);
        database.always = Fault.NO_CONNECTION;
        assertTrue(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::sell)));
    }

    private String keepSelling() {
        return ledger.keepTrying(dao -> {
            database.working++;
            return "listed";
        }).join();
    }

    @Test
    void goodsWithoutAnOwnerAreStoredOnceTheDatabaseIsBack() {
        database.faults.add(Fault.NO_CONNECTION);
        database.faults.add(Fault.COMMIT_LOST);
        database.faults.add(Fault.NONE); // Finds out that it did not happen
        database.faults.add(Fault.NO_CONNECTION);
        assertEquals("listed", keepSelling());
        assertEquals(1, database.listed);
    }

    @Test
    void goodsThatMayBeStoredAreNotStoredAgain() {
        database.faults.add(Fault.ANSWER_LOST);
        for (int i = 0; i < 6; i++) {
            database.faults.add(Fault.NO_CONNECTION);
        }
        assertTrue(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::keepSelling)));
        assertEquals(1, database.listed);
    }

    @Test
    void storingGoodsGivesUpWithACertainError() {
        database.always = Fault.NO_CONNECTION;
        assertFalse(UnknownOutcomeException.is(assertThrows(CompletionException.class, this::keepSelling)));
        assertEquals(0, database.listed);
    }
}
