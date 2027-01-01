package de.erethon.hephaestus.cosmetics;

import de.erethon.hephaestus.TestDatabase;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "TEST_DATABASE_URL", matches = ".+")
class CosmeticDatabaseTest {

    private final UUID account = UUID.randomUUID();
    private final UUID character = UUID.randomUUID();
    private Jdbi jdbi;

    @BeforeEach
    void createTables() {
        jdbi = TestDatabase.create();
        jdbi.useExtension(CosmeticDao.class, CosmeticDatabase::createTables);
    }

    private boolean unlock(UUID grantId) {
        return jdbi.inTransaction(handle -> CosmeticDatabase.unlock(handle.attach(CosmeticDao.class), account, "woodland_blade", "bought:herone", grantId));
    }

    @Test
    void aLookIsOnlySoldOnce() {
        UUID purchase = UUID.randomUUID();
        assertTrue(unlock(purchase));
        // The same purchase asks again after a lost answer
        assertTrue(unlock(purchase));
        assertFalse(unlock(UUID.randomUUID()));
    }

    @Test
    void oldFilesKeepTheirSourcesAndCanBeImportedAgain() {
        YamlConfiguration old = new YamlConfiguration();
        old.set("unlocks.woodland_blade", List.of("dungeon:crypt", "staff:restored"));
        old.set("characters." + character + ".main-hand", "woodland_blade");
        jdbi.useExtension(CosmeticDao.class, dao -> {
            CosmeticDatabase.importAccount(dao, account, old);
            CosmeticDatabase.importAccount(dao, account, old);
            CosmeticData data = CosmeticDatabase.read(dao, account);
            assertEquals(Set.of("dungeon:crypt", "staff:restored"), data.sources("woodland_blade"));
            assertEquals("woodland_blade", data.worn(character, CosmeticDatabase.MAIN_HAND));
            // Other sources still unlock it
            dao.revoke(account, "woodland_blade", "staff:restored");
            assertEquals(Set.of("dungeon:crypt"), CosmeticDatabase.read(dao, account).sources("woodland_blade"));
        });
    }
}
