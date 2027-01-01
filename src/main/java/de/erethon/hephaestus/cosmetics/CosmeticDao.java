package de.erethon.hephaestus.cosmetics;

import org.jdbi.v3.sqlobject.config.RegisterConstructorMapper;
import org.jdbi.v3.sqlobject.customizer.Bind;
import org.jdbi.v3.sqlobject.statement.SqlQuery;
import org.jdbi.v3.sqlobject.statement.SqlUpdate;

import java.util.List;
import java.util.UUID;

public interface CosmeticDao {

    record OwnedRow(String cosmeticId, String source) {
    }

    record WornRow(UUID characterId, String slot, String cosmeticId) {
    }

    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS cosmetic_owned (
            account UUID NOT NULL,
            cosmetic_id VARCHAR(255) NOT NULL,
            source VARCHAR(128) NOT NULL,
            grant_id UUID NOT NULL,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            PRIMARY KEY (account, cosmetic_id, source)
        )
        """)
    void createOwnedTable();

    @SqlUpdate("""
        CREATE TABLE IF NOT EXISTS cosmetic_worn (
            character_id UUID NOT NULL,
            slot VARCHAR(32) NOT NULL,
            account UUID NOT NULL,
            cosmetic_id VARCHAR(255) NOT NULL,
            PRIMARY KEY (character_id, slot)
        )
        """)
    void createWornTable();

    @SqlUpdate("CREATE INDEX IF NOT EXISTS idx_cosmetic_worn_account ON cosmetic_worn(account)")
    void createWornIndex();

    @SqlQuery("SELECT cosmetic_id, source FROM cosmetic_owned WHERE account = :account")
    @RegisterConstructorMapper(OwnedRow.class)
    List<OwnedRow> getOwned(@Bind("account") UUID account);

    @SqlQuery("SELECT character_id, slot, cosmetic_id FROM cosmetic_worn WHERE account = :account")
    @RegisterConstructorMapper(WornRow.class)
    List<WornRow> getWorn(@Bind("account") UUID account);

    /** Only one transaction at a time can change what an account owns, until it ends. */
    @SqlQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtext('cosmetics:' || CAST(:account AS TEXT)))")
    int lock(@Bind("account") UUID account);

    @SqlQuery("SELECT grant_id FROM cosmetic_owned WHERE account = :account AND cosmetic_id = :cosmeticId")
    List<UUID> getGrants(@Bind("account") UUID account, @Bind("cosmeticId") String cosmeticId);

    @SqlUpdate("""
        INSERT INTO cosmetic_owned (account, cosmetic_id, source, grant_id)
        VALUES (:account, :cosmeticId, :source, :grantId)
        ON CONFLICT DO NOTHING
        """)
    void grant(@Bind("account") UUID account, @Bind("cosmeticId") String cosmeticId, @Bind("source") String source, @Bind("grantId") UUID grantId);

    @SqlUpdate("DELETE FROM cosmetic_owned WHERE account = :account AND cosmetic_id = :cosmeticId AND source = :source")
    void revoke(@Bind("account") UUID account, @Bind("cosmeticId") String cosmeticId, @Bind("source") String source);

    @SqlUpdate("""
        INSERT INTO cosmetic_worn (character_id, slot, account, cosmetic_id)
        VALUES (:character, :slot, :account, :cosmeticId)
        ON CONFLICT (character_id, slot) DO UPDATE SET cosmetic_id = EXCLUDED.cosmetic_id
        """)
    void wear(@Bind("account") UUID account, @Bind("character") UUID character, @Bind("slot") String slot, @Bind("cosmeticId") String cosmeticId);

    @SqlUpdate("""
        INSERT INTO cosmetic_worn (character_id, slot, account, cosmetic_id)
        VALUES (:character, :slot, :account, :cosmeticId)
        ON CONFLICT DO NOTHING
        """)
    void importWorn(@Bind("account") UUID account, @Bind("character") UUID character, @Bind("slot") String slot, @Bind("cosmeticId") String cosmeticId);

    @SqlUpdate("DELETE FROM cosmetic_worn WHERE character_id = :character AND slot = :slot")
    void takeOff(@Bind("character") UUID character, @Bind("slot") String slot);
}
