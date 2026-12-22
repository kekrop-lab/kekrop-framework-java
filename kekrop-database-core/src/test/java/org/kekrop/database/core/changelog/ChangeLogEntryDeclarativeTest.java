package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CORE-DECLARATIVE-5.
/**
 * Bucket-A contract oracle for {@link ChangeLogEntry.Declarative}: its
 * own {@code apply} renders the carried {@link ChangeLogOperation} through {@link
 * org.kekrop.database.core.dialect.Dialect#changeLogDdl} and executes every returned statement, in order,
 * against the connection — real SQL-text correctness is {@code PostgresDialectTest}'s job, this class
 * covers only the entry's own rendering/execution shape, driven against {@link StubChangeLogDdlDialect}
 * and {@link FakeChangeLogConnection}, never a real dialect or database.
 */
@DisplayName("ChangeLogEntry.Declarative contract")
class ChangeLogEntryDeclarativeTest {

    @Test
    @DisplayName(
            "id()/checksum() return exactly what was supplied - never computed by this entry itself")
    void idAndChecksumAreSuppliedVerbatim() {
        ChangeLogOperation operation = new ChangeLogOperation.DropTable("kekrop_legacy");
        ChangeLogEntry.Declarative entry =
                new ChangeLogEntry.Declarative("drop-legacy", "checksum-1", operation);

        assertThat(entry.id()).isEqualTo("drop-legacy");
        assertThat(entry.checksum()).isEqualTo("checksum-1");
        assertThat(entry.operation()).isEqualTo(operation);
    }

    @Test
    @DisplayName(
            "Two Declarative entries built from the same id/checksum/operation are equal - the "
                    + "canonical-form stability RawStatement already relies on")
    void structuralEqualityIsStable() {
        ChangeLogOperation operation = new ChangeLogOperation.DropTable("kekrop_legacy");
        ChangeLogEntry.Declarative a =
                new ChangeLogEntry.Declarative("drop-legacy", "c1", operation);
        ChangeLogEntry.Declarative b =
                new ChangeLogEntry.Declarative("drop-legacy", "c1", operation);

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }

    @Test
    @DisplayName(
            "apply() renders the operation through Dialect.changeLogDdl and executes every returned "
                    + "statement, in order, against the connection")
    void applyRendersThroughDialectAndExecutesEveryStatementInOrder() throws Exception {
        ChangeLogOperation operation =
                new ChangeLogOperation.RenameTable("kekrop_old", "kekrop_new");
        StubChangeLogDdlDialect dialect =
                new StubChangeLogDdlDialect(List.of("ALTER TABLE kekrop_old RENAME TO kekrop_new"));
        ChangeLogEntry.Declarative entry =
                new ChangeLogEntry.Declarative("rename-legacy", "c1", operation);
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        entry.apply(connection.asConnection(), dialect);

        assertThat(dialect.lastOperation()).isEqualTo(operation);
        assertThat(connection.executedSql())
                .containsExactly("ALTER TABLE kekrop_old RENAME TO kekrop_new");
    }

    @Test
    @DisplayName(
            "apply() executes a multi-statement rendering (the add-column triple's own shape) in the "
                    + "exact order Dialect.changeLogDdl returned them")
    void applyExecutesEveryStatementOfAMultiStatementRenderingInOrder() throws Exception {
        ChangeLogOperation operation = new ChangeLogOperation.DropTable("kekrop_legacy");
        List<String> rendered =
                List.of(
                        "ALTER TABLE kekrop_user ADD COLUMN score bigint",
                        "UPDATE kekrop_user SET score = 0 WHERE score IS NULL",
                        "ALTER TABLE kekrop_user ALTER COLUMN score SET NOT NULL");
        StubChangeLogDdlDialect dialect = new StubChangeLogDdlDialect(rendered);
        ChangeLogEntry.Declarative entry =
                new ChangeLogEntry.Declarative("add-score", "c1", operation);
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        entry.apply(connection.asConnection(), dialect);

        assertThat(connection.executedSql()).containsExactlyElementsOf(rendered);
    }

    @Test
    @DisplayName(
            "apply() propagates a failure of one rendered statement, and never executes the "
                    + "statements after it")
    void applyPropagatesAFailureAndStopsAtIt() throws java.sql.SQLException {
        ChangeLogOperation operation = new ChangeLogOperation.DropTable("kekrop_legacy");
        List<String> rendered = List.of("DROP TABLE kekrop_legacy_a", "DROP TABLE kekrop_legacy_b");
        StubChangeLogDdlDialect dialect = new StubChangeLogDdlDialect(rendered);
        ChangeLogEntry.Declarative entry =
                new ChangeLogEntry.Declarative("drop-legacy", "c1", operation);
        FakeChangeLogConnection connection = new FakeChangeLogConnection();
        connection.failSqlWith("DROP TABLE kekrop_legacy_a");

        try (Connection jdbcConnection = connection.asConnection()) {
            assertThatThrownBy(() -> entry.apply(jdbcConnection, dialect))
                    .isInstanceOf(java.sql.SQLException.class);
        }
        assertThat(connection.executedSql())
                .as("the failing statement was attempted, the one after it never was")
                .containsExactly("DROP TABLE kekrop_legacy_a");
    }
}
