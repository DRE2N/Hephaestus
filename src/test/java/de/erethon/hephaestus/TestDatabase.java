package de.erethon.hephaestus;

import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.postgres.PostgresPlugin;
import org.jdbi.v3.sqlobject.SqlObjectPlugin;

import java.util.UUID;

/** A new, empty schema in the database of TEST_DATABASE_URL. */
public final class TestDatabase {

    private TestDatabase() {
    }

    public static Jdbi create() {
        String url = System.getenv("TEST_DATABASE_URL");
        String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
        Jdbi.create(url).useHandle(handle -> handle.execute("CREATE SCHEMA " + schema));
        return Jdbi.create(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema)
                .installPlugin(new SqlObjectPlugin()).installPlugin(new PostgresPlugin());
    }
}
