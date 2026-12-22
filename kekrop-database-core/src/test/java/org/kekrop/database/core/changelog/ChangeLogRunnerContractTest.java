package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;

/**
 * Pins the parts of {@link ChangeLogRunner}'s contract the neighbouring runner suites leave open:
 * DATABASE-CORE-RUNNER-3 (a failing lock release), DATABASE-CORE-RUNNER-8 (a missing or duplicate release),
 * DATABASE-CORE-RUNNER-9 (the guarded connection rejects rollback and setAutoCommit as well),
 * DATABASE-CORE-RUNNER-11 (the connection's own auto-commit value is restored on every path) and
 * DATABASE-CORE-RUNNER-12 (the history table's logical name).
 */
@DisplayName("ChangeLogRunner contract (lock release, release validation, guarded connection)")
class ChangeLogRunnerContractTest {

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                "fake-changelog-dialect",
                "changelog-runner-contract-test",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull ChangeLogEntry.RawStatement entry(
            @NotNull String id, @NotNull String sql) {
        return new ChangeLogEntry.RawStatement(id, "checksum-of-" + id, sql);
    }

    private static @NotNull ChangeLog logOf(
            @NotNull List<String> heads, @NotNull ChangeLogRelease... releases) {
        return new ChangeLog("changelog-runner-contract-test", heads, List.of(releases), List.of());
    }

    private static @NotNull FakeChangeLogDialect populatedDialect() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        return dialect;
    }

    // --- RUNNER-3: the lock release
    // ----------------------------------------------------------------------

    @Test
    @DisplayName(
            "a failing lock release after success throws KekropDatabaseException with the cause")
    void aFailingLockReleaseAfterSuccessThrows() {
        FakeChangeLogDialect dialect = populatedDialect();
        SQLException unlockFailure = new SQLException("unlock failed");
        dialect.failNextUnlockWith(unlockFailure);
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(entry("e1", "SELECT 1")), "v1-sum");

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                new FakeChangeLogConnection().asConnection(),
                                config(),
                                logOf(List.of("v1"), v1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Failed to release the change-log lock.")
                .hasCause(unlockFailure);
    }

    @Test
    @DisplayName(
            "a failing lock release after a real failure is attached as suppressed and never replaces it")
    void aFailingLockReleaseAfterARealFailureIsSuppressed() {
        FakeChangeLogDialect dialect = populatedDialect();
        SQLException unlockFailure = new SQLException("unlock failed");
        dialect.failNextUnlockWith(unlockFailure);

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                new FakeChangeLogConnection().asConnection(),
                                config(),
                                logOf(List.of("missing"))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("missing")
                .satisfies(failure ->
                        assertThat(failure.getSuppressed()).containsExactly(unlockFailure));
    }

    // --- RUNNER-8: a missing, duplicate or cyclic release
    // ---------------------------------------------------

    @Test
    @DisplayName(
            "a head that is not among the supplied releases fails the open and releases the lock")
    void aMissingHeadReleaseFailsTheOpen() {
        FakeChangeLogDialect dialect = populatedDialect();
        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(), "v1-sum");

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                new FakeChangeLogConnection().asConnection(),
                                config(),
                                logOf(List.of("v2"), v1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("'v2'")
                .hasMessageContaining("not present");

        assertThat(dialect.unlockCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "an 'after' pointer to a release that is not supplied fails the open and releases the lock")
    void aMissingParentReleaseFailsTheOpen() {
        FakeChangeLogDialect dialect = populatedDialect();
        ChangeLogRelease v2 = new ChangeLogRelease("v2", List.of("v1"), List.of(), "v2-sum");

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                new FakeChangeLogConnection().asConnection(),
                                config(),
                                logOf(List.of("v2"), v2)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("'v1'")
                .hasMessageContaining("not present");

        assertThat(dialect.unlockCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("a duplicate release id fails the open and releases the lock")
    void aDuplicateReleaseIdFailsTheOpen() {
        FakeChangeLogDialect dialect = populatedDialect();
        ChangeLogRelease first = new ChangeLogRelease("v1", List.of(), List.of(), "sum-a");
        ChangeLogRelease second = new ChangeLogRelease("v1", List.of(), List.of(), "sum-b");

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                new FakeChangeLogConnection().asConnection(),
                                config(),
                                logOf(List.of("v1"), first, second)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Duplicate")
                .hasMessageContaining("'v1'");

        assertThat(dialect.unlockCalls()).isEqualTo(1);
    }

    // --- RUNNER-9: rollback and setAutoCommit are rejected on the guarded connection
    // ----------------------------

    @Test
    @DisplayName(
            "an entry that rolls the connection back itself is rejected by name and rolled back")
    void anEntryThatRollsBackItselfIsRejected() {
        FakeChangeLogDialect dialect = populatedDialect();
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                connection.asConnection(),
                                config(),
                                singleJavaEntry(SelfRollingBackSchemaChange.class)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("must not roll back");

        assertThat(dialect.appliedSnapshot()).isEmpty();
        assertThat(connection.events()).doesNotContain("commit");
    }

    @Test
    @DisplayName(
            "an entry that changes the connection's auto-commit itself is rejected by name and rolled back")
    void anEntryThatChangesAutoCommitItselfIsRejected() {
        FakeChangeLogDialect dialect = populatedDialect();
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                connection.asConnection(),
                                config(),
                                singleJavaEntry(AutoCommitChangingSchemaChange.class)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("must not change the connection's autocommit");

        assertThat(dialect.appliedSnapshot()).isEmpty();
        assertThat(connection.events()).doesNotContain("commit");
    }

    // --- RUNNER-11: the connection's own auto-commit value is restored on every path
    // ------------------------------

    @Test
    @DisplayName(
            "the original auto-commit value is restored after a commit and after a rollback, never a "
                    + "hard-coded true")
    void theOriginalAutoCommitValueIsRestoredOnBothPaths() {
        FakeChangeLogConnection committed = new FakeChangeLogConnection();
        committed.startWithAutoCommit(false);
        ChangeLogRunner.apply(
                populatedDialect(),
                committed.asConnection(),
                config(),
                logOf(
                        List.of("v1"),
                        new ChangeLogRelease(
                                "v1", List.of(), List.of(entry("e1", "SELECT 1")), "s")));

        assertThat(committed.events())
                .containsExactly("autoCommit=false", "commit", "autoCommit=false");

        FakeChangeLogConnection rolledBack = new FakeChangeLogConnection();
        rolledBack.startWithAutoCommit(false);
        rolledBack.failSqlWith("SELECT broken");
        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                populatedDialect(),
                                rolledBack.asConnection(),
                                config(),
                                logOf(
                                        List.of("v1"),
                                        new ChangeLogRelease(
                                                "v1",
                                                List.of(),
                                                List.of(entry("e1", "SELECT broken")),
                                                "s"))))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(rolledBack.events())
                .containsExactly("autoCommit=false", "rollback", "autoCommit=false");
    }

    // --- DATABASE-CORE-JAVAENTRY-2: a construction failure goes through the per-entry transaction
    // ---------------

    @Test
    @DisplayName(
            "a Java-class entry whose class cannot be loaded fails the open naming the class, rolls its "
                    + "entry back and is never recorded")
    void aJavaClassEntryNamingAMissingClassIsRolledBackLikeAnyEntryFailure() {
        FakeChangeLogDialect dialect = populatedDialect();
        FakeChangeLogConnection connection = new FakeChangeLogConnection();
        String missing = "org.kekrop.database.core.changelog.NoSuchSchemaChangeEither";
        AttributeMeta resultingType =
                new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);
        ChangeLogEntry entry =
                new ChangeLogEntry.JavaClassEntry(
                        "java-entry",
                        "checksum",
                        missing,
                        new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                                "kekrop_widget", "quantity", resultingType));

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect,
                                connection.asConnection(),
                                config(),
                                logOf(
                                        List.of("v1"),
                                        new ChangeLogRelease(
                                                "v1", List.of(), List.of(entry), "v1-sum"))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(missing);

        assertThat(connection.events()).contains("rollback").doesNotContain("commit");
        assertThat(dialect.appliedSnapshot()).isEmpty();
    }

    // --- RUNNER-12: the history table's logical name
    // ---------------------------------------------------------------

    @Test
    @DisplayName("the history table's logical name is schema_history")
    void theHistoryTableLogicalNameIsSchemaHistory() {
        assertThat(ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME).isEqualTo("schema_history");
    }

    // --- fixtures
    // ----------------------------------------------------------------------------------------------------

    private static @NotNull ChangeLog singleJavaEntry(@NotNull Class<? extends SchemaChange> type) {
        AttributeMeta resultingType =
                new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);
        ChangeLogEntry entry =
                new ChangeLogEntry.JavaClassEntry(
                        "java-entry",
                        "checksum",
                        type.getName(),
                        new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                                "kekrop_widget", "quantity", resultingType));
        return logOf(
                List.of("v1"), new ChangeLogRelease("v1", List.of(), List.of(entry), "v1-sum"));
    }

    /** Violates the transaction-boundary contract by rolling the connection back itself. */
    public static final class SelfRollingBackSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            connection.rollback();
        }
    }

    /** Violates the transaction-boundary contract by changing the auto-commit mode itself. */
    public static final class AutoCommitChangingSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            connection.setAutoCommit(true);
        }
    }
}
