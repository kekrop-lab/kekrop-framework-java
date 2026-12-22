package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-PostgreSQL proof of the {@code NULLS NOT DISTINCT} unique index as the dialect renders it: the index
 * is created with {@code pg_index.indnullsnotdistinct = true}, a second row equal to the first in every
 * indexed column, NULLs included, is refused by the database and surfaces as a {@link
 * KekropDatabaseException} wrapping the PostgreSQL unique violation (SQLSTATE 23505), while the plain unique
 * index over the same column still lets any number of NULL rows coexist.
 *
 * <p>The reconciliation side (an unchanged flagged index plans nothing, a flipped flag plans one drop and one
 * create) is {@code NullsNotDistinctIndexReconciliationIT}.
 */
@ExtendWith(PostgresItExtension.class)
class NullsNotDistinctIndexIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String FLAGGED_TABLE = "nnd_flagged_it";
    private static final String PLAIN_TABLE = "nnd_plain_it";

    private static final String UNIQUE_VIOLATION = "23505";

    private static CrudExecutor executor;

    private static @NotNull TableMeta table(@NotNull String name, boolean nullsNotDistinct) {
        List<AttributeMeta> attributes =
                List.of(
                        new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null),
                        new AttributeMeta("region", ColumnType.STRING, 64, -1, -1, false, null),
                        new AttributeMeta("qty", ColumnType.INT, -1, -1, -1, false, null));
        List<IndexMeta> indexes =
                List.of(
                        new IndexMeta(
                                List.of("region", "qty"),
                                true,
                                "",
                                IndexMethod.BTREE,
                                GinOperatorClass.JSONB_OPS,
                                nullsNotDistinct));
        return new TableMeta(name, SchemaMode.MANAGED, attributes, indexes);
    }

    @BeforeAll
    static void registerEntities() {
        EntityRegistry.register(FlaggedEntity.class, table(FLAGGED_TABLE, true));
        EntityRegistry.registerAccess(
                FlaggedEntity.class, new UpsertItAccess<>(FlaggedEntity::new, false));
        EntityRegistry.register(PlainEntity.class, table(PLAIN_TABLE, false));
        EntityRegistry.registerAccess(
                PlainEntity.class, new UpsertItAccess<>(PlainEntity::new, false));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
    }

    @BeforeEach
    void createTables(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (TableMeta table : List.of(table(FLAGGED_TABLE, true), table(PLAIN_TABLE, false))) {
                for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(table))) {
                    statement.execute(ddl);
                }
                for (IndexMeta index : table.indexes()) {
                    for (String ddl :
                            DIALECT.ddl(new SchemaOperation.CreateIndex(table.name(), index))) {
                        statement.execute(ddl);
                    }
                }
            }
        }
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-ANNOTATION-19.
    @Test
    void theFlaggedIndexIsCreatedWithIndnullsnotdistinctTrueAndThePlainOneWithFalse(
            Connection connection) throws SQLException {
        assertThat(indnullsnotdistinct(connection, FLAGGED_TABLE)).containsExactly(true);
        assertThat(indnullsnotdistinct(connection, PLAIN_TABLE)).containsExactly(false);
    }

    // Pins DATABASE-ANNOTATION-19, DATABASE-CORE-CRUD-13.
    @Test
    void aSecondRowEqualInEveryIndexedColumnNullsIncludedIsRefusedAsAUniqueViolation() {
        executor.save(row(new FlaggedEntity(), null, null));

        assertThatThrownBy(() -> executor.save(row(new FlaggedEntity(), null, null)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(UNIQUE_VIOLATION));
    }

    // Pins DATABASE-ANNOTATION-19, DATABASE-CORE-CRUD-13.
    @Test
    void aSecondRowEqualInTheNonNullColumnWithTheOtherNullIsRefused() {
        executor.save(row(new FlaggedEntity(), "eu", null));

        assertThatThrownBy(() -> executor.save(row(new FlaggedEntity(), "eu", null)))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(UNIQUE_VIOLATION));
    }

    // Pins DATABASE-ANNOTATION-19.
    @Test
    void rowsThatDifferInAnIndexedColumnCoexistUnderTheFlaggedIndex(Connection connection)
            throws SQLException {
        executor.save(row(new FlaggedEntity(), null, null));
        executor.save(row(new FlaggedEntity(), "eu", null));
        executor.save(row(new FlaggedEntity(), null, 1));

        assertThat(count(connection, FLAGGED_TABLE)).isEqualTo(3);
    }

    // Pins DATABASE-ANNOTATION-19, DATABASE-ANNOTATION-6.
    @Test
    void thePlainUniqueIndexStillTreatsNullsAsDistinct(Connection connection) throws SQLException {
        executor.save(row(new PlainEntity(), null, null));
        executor.save(row(new PlainEntity(), null, null));

        assertThat(count(connection, PLAIN_TABLE)).isEqualTo(2);
    }

    // --------------------------------------------------------------------------------------------

    private static <E extends UpsertItEntity> @NotNull E row(
            @NotNull E entity, @Nullable String region, @Nullable Integer qty) {
        entity.setRegion(region);
        entity.setQty(qty);
        return entity;
    }

    private static @Nullable String sqlState(@NotNull Throwable failure) {
        Throwable cause = failure.getCause();
        while (cause != null && !(cause instanceof SQLException)) {
            cause = cause.getCause();
        }
        return cause == null ? null : ((SQLException) cause).getSQLState();
    }

    private static @NotNull List<Boolean> indnullsnotdistinct(
            @NotNull Connection connection, @NotNull String table) throws SQLException {
        String sql =
                "SELECT indnullsnotdistinct FROM pg_catalog.pg_index "
                        + "WHERE indrelid = ?::regclass AND NOT indisprimary";
        List<Boolean> flags = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    flags.add(rs.getBoolean(1));
                }
            }
        }
        return flags;
    }

    private static long count(@NotNull Connection connection, @NotNull String table)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Registered under the flagged table; {@code EntityRegistry} is keyed by the exact class. */
    static final class FlaggedEntity extends UpsertItEntity {}

    /** Registered under the plain unique table. */
    static final class PlainEntity extends UpsertItEntity {}
}
