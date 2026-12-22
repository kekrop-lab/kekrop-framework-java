package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-CRUD-19, DATABASE-CORE-CRUD-13.
/**
 * Pins which database failures {@link CrudExecutor} re-addresses as an invalid-JSON rejection: only an
 * invalid-text SQLSTATE (22P02 or 22032) on a table that has {@code JSONB} columns, naming the table and
 * every {@code JSONB} column, with the original {@link SQLException} kept as the cause.
 */
@DisplayName("CrudExecutor invalid-JSON failure translation")
class CrudExecutorInvalidJsonTest {

    private static class Row implements KekropEntity {
        private final @Nullable Long id;

        Row(@Nullable Long id) {
            this.id = id;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class PlainRow extends Row {
        PlainRow(@Nullable Long id) {
            super(id);
        }
    }

    private static final class OneJsonRow extends Row {
        OneJsonRow(@Nullable Long id) {
            super(id);
        }
    }

    private static final class TwoJsonRow extends Row {
        TwoJsonRow(@Nullable Long id) {
            super(id);
        }
    }

    private static final class RowAccess<E extends Row> implements EntityAccess<E> {
        @Override
        public @Nullable Object attributeValue(@NotNull E entity, @NotNull String attributeName) {
            return null;
        }

        @Override
        public void writeId(@NotNull E entity, long id) {}

        @Override
        public @Nullable Long versionValue(@NotNull E entity) {
            return null;
        }

        @Override
        public void writeVersion(@NotNull E entity, long version) {}

        @Override
        public @NotNull E fromRow(@NotNull ResultSet row) {
            throw new AssertionError("no row is ever read in this test");
        }
    }

    @BeforeAll
    static void registerEntities() {
        EntityRegistry.register(
                PlainRow.class,
                new TableMeta(
                        "invalid_json_plain",
                        SchemaMode.MANAGED,
                        List.of(
                                new AttributeMeta(
                                        "label", ColumnType.TEXT, -1, -1, -1, false, null)),
                        List.of()));
        EntityRegistry.registerAccess(PlainRow.class, new RowAccess<>());
        EntityRegistry.register(
                OneJsonRow.class,
                new TableMeta(
                        "invalid_json_one",
                        SchemaMode.MANAGED,
                        List.of(
                                new AttributeMeta(
                                        "label", ColumnType.TEXT, -1, -1, -1, false, null),
                                new AttributeMeta(
                                        "doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                        List.of()));
        EntityRegistry.registerAccess(OneJsonRow.class, new RowAccess<>());
        EntityRegistry.register(
                TwoJsonRow.class,
                new TableMeta(
                        "invalid_json_two",
                        SchemaMode.MANAGED,
                        List.of(
                                new AttributeMeta(
                                        "first_doc", ColumnType.JSONB, -1, -1, -1, false, null),
                                new AttributeMeta(
                                        "second_doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                        List.of()));
        EntityRegistry.registerAccess(TwoJsonRow.class, new RowAccess<>());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        return new CrudExecutor(
                new TestDialect(), new TransactionContext(FakeConnection.dataSource(script)), "");
    }

    private static @NotNull Script failingUpdate(@NotNull SQLException failure) {
        Script script = new Script();
        script.failOnExecuteUpdate = failure;
        return script;
    }

    @Test
    @DisplayName(
            "22P02 on a table with no JSONB column is not re-addressed: same generic message, same cause")
    void invalidTextOnATableWithoutJsonbPassesThroughUnchanged() {
        SQLException failure = new SQLException("bad text", "22P02");

        assertThatThrownBy(() -> executor(failingUpdate(failure)).save(new PlainRow(5L)))
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessage("Database operation failed.")
                .hasCause(failure);
    }

    @Test
    @DisplayName(
            "22P02 on a table with one JSONB column names the table and the column and keeps the cause")
    void invalidTextOnAJsonbTableNamesTableAndColumn() {
        SQLException failure = new SQLException("invalid input syntax for type json", "22P02");

        assertThatThrownBy(() -> executor(failingUpdate(failure)).save(new OneJsonRow(5L)))
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("invalid_json_one")
                .hasMessageContaining("[doc]")
                .hasMessageContaining("invalid input syntax for type json")
                .hasCause(failure);
    }

    @Test
    @DisplayName("SQLSTATE 22032 (invalid_json_text) is translated like 22P02")
    void invalidJsonTextStateIsTranslated() {
        SQLException failure = new SQLException("invalid json text", "22032");

        assertThatThrownBy(() -> executor(failingUpdate(failure)).save(new OneJsonRow(5L)))
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("invalid_json_one")
                .hasMessageContaining("[doc]")
                .hasCause(failure);
    }

    @Test
    @DisplayName("a table with several JSONB columns lists every candidate column in the message")
    void severalJsonbColumnsAreAllListed() {
        SQLException failure = new SQLException("invalid input syntax for type json", "22P02");

        assertThatThrownBy(() -> executor(failingUpdate(failure)).save(new TwoJsonRow(5L)))
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("invalid_json_two")
                .hasMessageContaining("[first_doc, second_doc]")
                .hasCause(failure);
    }

    @Test
    @DisplayName(
            "any other SQLSTATE on a JSONB table stays the generic wrapped failure with its cause")
    void otherSqlStatesOnAJsonbTableAreNotTranslated() {
        SQLException failure = new SQLException("duplicate key", "23505");

        assertThatThrownBy(() -> executor(failingUpdate(failure)).save(new OneJsonRow(5L)))
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessage("Database operation failed.")
                .hasCause(failure);
    }

    @Test
    @DisplayName("a query failure (a JSONB value in a condition) is translated too")
    void readFailuresAreTranslated() {
        SQLException failure = new SQLException("invalid input syntax for type json", "22P02");
        Script script = new Script();
        script.failOnExecuteQuery = failure;

        assertThatThrownBy(() -> new TableController<>(OneJsonRow.class, executor(script)).fetch())
                .isExactlyInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("[doc]")
                .hasCause(failure);
    }
}
