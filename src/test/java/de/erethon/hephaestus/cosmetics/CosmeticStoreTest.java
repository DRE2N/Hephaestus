package de.erethon.hephaestus.cosmetics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CosmeticStoreTest {

    @TempDir
    Path directory;

    @Test
    void revokingOneSourcePreservesOtherUnlocksAndCharacterSelections() throws Exception {
        UUID account = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        String cosmetic = "woodland_blade";
        String firstSelection = "characters." + first + ".main-hand";
        String secondSelection = "characters." + second + ".main-hand";

        CosmeticStore store = new CosmeticStore(directory);
        var data = store.load(account);
        assertTrue(CosmeticStore.changeGrant(data, cosmetic, "earned:tutorial", true));
        assertTrue(CosmeticStore.changeGrant(data, cosmetic, "staff:restored", true));
        assertFalse(CosmeticStore.changeGrant(data, cosmetic, "staff:restored", true));
        data.set(firstSelection, cosmetic);
        store.save(account, data);

        var reloaded = store.load(account);
        assertTrue(CosmeticStore.changeGrant(reloaded, cosmetic, "staff:restored", false));
        assertFalse(CosmeticStore.changeGrant(reloaded, cosmetic, "staff:restored", false));
        store.save(account, reloaded);

        var persisted = store.load(account);
        assertEquals(List.of("earned:tutorial"), CosmeticStore.sources(persisted, cosmetic));
        assertEquals(cosmetic, persisted.getString(firstSelection));
        assertNull(persisted.getString(secondSelection));
        assertTrue(CosmeticStore.sources(store.load(UUID.randomUUID()), cosmetic).isEmpty());
    }
}
