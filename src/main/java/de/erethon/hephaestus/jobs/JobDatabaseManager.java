package de.erethon.hephaestus.jobs;

import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.jobs.crafting.CraftingProgressDao;
import de.erethon.hephaestus.utils.DatabaseWorkers;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class JobDatabaseManager extends EDatabaseManager {

    /** Also the number of threads, as each of them uses one connection at a time. */
    public static final int CONNECTIONS = 2;

    private CharacterJobDao characterJobDao;

    public JobDatabaseManager(BedrockDBConnection connection) {
        super(connection, new DatabaseWorkers("job", CONNECTIONS));
    }

    /** Blocks until everything is written. */
    @Override
    public void close() {
        DatabaseWorkers.close((DatabaseWorkers) asyncExecutor, dataSource, Hephaestus.INSTANCE.getLogger());
    }

    @Override
    protected CompletableFuture<Void> initializeSchema() {
        return CompletableFuture.runAsync(() -> {
            try {
                jdbi.useHandle(handle -> {
                    CharacterJobDao dao = handle.attach(CharacterJobDao.class);
                    dao.createTable();
                    CraftingProgressDao craftingDao = handle.attach(CraftingProgressDao.class);
                    craftingDao.createDiscoveredRecipesTable();
                    craftingDao.createRecipeCraftsTable();
                });
            } catch (Exception e) {
                throw new RuntimeException("Failed to initialize job database schema", e);
            }
        }, asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
    }

    public CompletableFuture<Void> setCharacterJob(UUID characterUuid, String jobId) {
        return executeAsync(handle -> {
            CharacterJobDao dao = handle.attach(CharacterJobDao.class);
            dao.setCharacterJob(characterUuid, jobId);
        });
    }

    public CompletableFuture<Optional<String>> getCharacterJobId(UUID characterUuid) {
        return queryAsync(handle -> {
            CharacterJobDao dao = handle.attach(CharacterJobDao.class);
            return dao.getCharacterJobId(characterUuid);
        });
    }

    public CompletableFuture<Void> removeCharacterJob(UUID characterUuid) {
        return executeAsync(handle -> {
            CharacterJobDao dao = handle.attach(CharacterJobDao.class);
            dao.removeCharacterJob(characterUuid);
        });
    }

    public CompletableFuture<Integer> getJobPlayerCount(String jobId) {
        return queryAsync(handle -> {
            CharacterJobDao dao = handle.attach(CharacterJobDao.class);
            return dao.getJobPlayerCount(jobId);
        });
    }
}
