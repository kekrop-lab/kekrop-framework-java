package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.postgres.PostgresDialect;
import org.kekrop.database.testkit.ConnectionSettings;

// Pins DATABASE-CORE-COLLATION-3, DATABASE-POSTGRES-COLLATION-3.
/**
 * Live-database proof of the existence check of a declared collation at open: a collation the database does
 * not have fails {@code open(...)} with a {@link KekropDatabaseException} naming the table, the column and
 * the collation, before any DDL of that open, and a collation the server's own {@code pg_collation} lists,
 * one an administrator created here included, is accepted.
 *
 * <p>{@code EntityRegistry} is process-wide and has no public reset, so each test registers a throwaway
 * entity and removes it again in {@link #leaveAValidRegistryBehind()} (see {@link
 * ColumnCollationSupport#unregister}); the declared collations are built through {@link
 * ColumnCollationSupport}.
 */
@ExtendWith(PostgresItExtension.class)
class ColumnCollationOpenIT {

    private static final String TABLE = "collation_open_names";

    private static final String DATABASE_NAME = "kekrop-it-collation-open";

    private interface UnknownCollationEntity extends KekropEntity {}

    private interface AdministratorCollationEntity extends KekropEntity {}

    @AfterEach
    void leaveAValidRegistryBehind() {
        ColumnCollationSupport.unregister(UnknownCollationEntity.class);
        ColumnCollationSupport.unregister(AdministratorCollationEntity.class);
    }

    @Test
    void anUnknownCollationFailsTheOpenNamingTheTableTheColumnAndTheCollationAndNoDdlHasRun(
            Connection connection) throws SQLException {
        EntityRegistry.register(
                UnknownCollationEntity.class,
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(
                                ColumnCollationSupport.stringColumn(
                                        "title", 50, "no-such-collation")),
                        List.of()));

        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase database = KekropDatabase.open(config())) {
                                // closed at once if the open unexpectedly succeeded
                                fail("the open must be refused, got %s", database);
                            }
                        })
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TABLE)
                .hasMessageContaining("title")
                .hasMessageContaining("no-such-collation");

        assertThat(publicTables(connection))
                .as("the failed open left the schema as it found it, no DDL of that open ran")
                .isEmpty();
    }

    @Test
    void aCollationCreatedByAnAdministratorIsAccepted(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE COLLATION administrator_ru FROM \"ru-x-icu\"");
        }
        EntityRegistry.register(
                AdministratorCollationEntity.class,
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(
                                ColumnCollationSupport.stringColumn(
                                        "title", 50, "administrator_ru")),
                        List.of()));

        try (KekropDatabase database = KekropDatabase.open(config())) {
            assertThat(database).isNotNull();
        }

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "title"))
                .isEqualTo("administrator_ru");
    }

    private static @NotNull KekropDatabaseConfig config() {
        ConnectionSettings settings = ItDatabaseSettings.resolve();
        return new KekropDatabaseConfig(
                settings.jdbcUrl(),
                settings.user(),
                settings.password(),
                PostgresDialect.NAME,
                DATABASE_NAME,
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull List<String> publicTables(@NotNull Connection connection)
            throws SQLException {
        List<String> tables = new java.util.ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }
}
