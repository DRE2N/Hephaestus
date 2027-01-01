package de.erethon.hephaestus.cosmetics;

import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.hephaestus.utils.DatabaseWorkers;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Who owns and wears which cosmetics. */
final class CosmeticDatabase extends EDatabaseManager {

    /** One thread, so changes are stored in the order they were made. */
    static final int CONNECTIONS = 1;
    static final String MAIN_HAND = "main-hand";
    static final String TITLE = "title";

    private static final int ATTEMPTS = 6;
    private static final int RETRY_MILLIS = 250;
    private static final String IMPORTED = ".imported";

    private final Logger logger;
    /** Done once the files of older versions are in the database. */
    private final CompletableFuture<Void> ready;

    /** @param oldFiles where older versions kept one file per account */
    CosmeticDatabase(BedrockDBConnection connection, Path oldFiles, Logger logger) {
        super(connection, new DatabaseWorkers("wardrobe", CONNECTIONS));
        this.logger = logger;
        ready = executeAsync(handle -> importFiles(handle.attach(CosmeticDao.class), oldFiles));
    }

    /** Blocks until everything is written. */
    @Override
    public void close() {
        DatabaseWorkers.close((DatabaseWorkers) asyncExecutor, dataSource, logger);
    }

    @Override
    protected CompletableFuture<Void> initializeSchema() {
        return CompletableFuture.runAsync(() -> jdbi.useHandle(handle -> createTables(handle.attach(CosmeticDao.class))), asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
    }

    static void createTables(CosmeticDao dao) {
        dao.createOwnedTable();
        dao.createWornTable();
        dao.createWornIndex();
    }

    CompletableFuture<CosmeticData> load(UUID account) {
        return ready.thenCompose(done -> queryAsync(handle -> read(handle.attach(CosmeticDao.class), account)));
    }

    static CosmeticData read(CosmeticDao dao, UUID account) {
        Map<String, Set<String>> owned = new HashMap<>();
        dao.getOwned(account).forEach(row -> owned.computeIfAbsent(row.cosmeticId(), id -> new HashSet<>()).add(row.source()));
        Map<UUID, Map<String, String>> worn = new HashMap<>();
        dao.getWorn(account).forEach(row -> worn.computeIfAbsent(row.characterId(), id -> new HashMap<>()).put(row.slot(), row.cosmeticId()));
        return new CosmeticData(owned, worn);
    }

    CompletableFuture<Void> changeGrant(UUID account, String cosmeticId, String source, boolean grant) {
        UUID id = UUID.randomUUID();
        return keepTrying(dao -> {
            dao.lock(account);
            if (grant) {
                dao.grant(account, cosmeticId, source, id);
            } else {
                dao.revoke(account, cosmeticId, source);
            }
            return null;
        }, 1, false);
    }

    /**
     * @return whether the account has it only since now. Fails with an {@link UnknownOutcomeException} if nobody can
     * tell, with any other error it has nothing
     */
    CompletableFuture<Boolean> unlock(UUID account, String cosmeticId, String source) {
        UUID id = UUID.randomUUID();
        return keepTrying(dao -> unlock(dao, account, cosmeticId, source, id), 1, false);
    }

    /** With the same grant ID this returns the same again, so it can be repeated after a lost answer. */
    static boolean unlock(CosmeticDao dao, UUID account, String cosmeticId, String source, UUID grantId) {
        dao.lock(account);
        List<UUID> grants = dao.getGrants(account, cosmeticId);
        if (!grants.isEmpty()) {
            return grants.contains(grantId);
        }
        dao.grant(account, cosmeticId, source, grantId);
        return true;
    }

    /** @param cosmeticId null to wear nothing */
    CompletableFuture<Void> wear(UUID account, UUID character, String slot, String cosmeticId) {
        return ready.thenCompose(done -> executeAsync(handle -> {
            CosmeticDao dao = handle.attach(CosmeticDao.class);
            if (cosmeticId == null) {
                dao.takeOff(character, slot);
            } else {
                dao.wear(account, character, slot, cosmeticId);
            }
        }));
    }

    private <T> CompletableFuture<T> keepTrying(Function<CosmeticDao, T> change, int attempt, boolean unsure) {
        AtomicBoolean sent = new AtomicBoolean();
        CompletableFuture<T> result = ready.thenCompose(done -> transactionAsync(handle -> {
            T value = change.apply(handle.attach(CosmeticDao.class));
            sent.set(true);
            return value;
        }));
        return result.handle((value, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(value);
            }
            // Without a commit the database takes everything back
            boolean maybe = unsure || sent.get();
            if (attempt >= ATTEMPTS) {
                return CompletableFuture.<T>failedFuture(maybe ? new UnknownOutcomeException("Nobody knows whether this was stored in cosmetic_owned", error) : error);
            }
            return CompletableFuture.runAsync(() -> {
            }, CompletableFuture.delayedExecutor((long) RETRY_MILLIS * attempt, TimeUnit.MILLISECONDS))
                    .thenCompose(waited -> keepTrying(change, attempt + 1, maybe));
        }).thenCompose(Function.identity());
    }

    private void importFiles(CosmeticDao dao, Path directory) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        List<Path> files;
        try (Stream<Path> found = Files.list(directory)) {
            files = found.filter(file -> file.getFileName().toString().endsWith(".yml")).toList();
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not read the old wardrobes in " + directory + ". The next start tries again", e);
            return;
        }
        int imported = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            try {
                YamlConfiguration data = new YamlConfiguration();
                data.load(file.toFile());
                importAccount(dao, UUID.fromString(name.substring(0, name.length() - ".yml".length())), data);
                Files.move(file, file.resolveSibling(name + IMPORTED));
                imported++;
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                logger.log(Level.SEVERE, "Could not import the wardrobe " + file + ". The next start tries again", e);
            }
        }
        if (imported > 0) {
            logger.info("Imported " + imported + " wardrobes into the database");
        }
    }

    /** Can run again after a part of it. */
    static void importAccount(CosmeticDao dao, UUID account, ConfigurationSection data) {
        ConfigurationSection unlocks = data.getConfigurationSection("unlocks");
        if (unlocks != null) {
            for (String cosmeticId : unlocks.getKeys(false)) {
                for (String source : unlocks.getStringList(cosmeticId)) {
                    dao.grant(account, cosmeticId, source, UUID.randomUUID());
                }
            }
        }
        ConfigurationSection characters = data.getConfigurationSection("characters");
        if (characters != null) {
            for (String character : characters.getKeys(false)) {
                String worn = characters.getString(character + "." + MAIN_HAND);
                if (worn != null) {
                    dao.importWorn(account, UUID.fromString(character), MAIN_HAND, worn);
                }
            }
        }
    }
}
