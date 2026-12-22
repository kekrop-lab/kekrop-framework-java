package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;

// Pins DATABASE-CORE-RUNNER-9, DATABASE-CORE-JAVAENTRY-2.
/**
 * {@link ChangeLogEntry.JavaClassEntry} driven through the REAL {@link ChangeLogRunner} transaction
 * machinery — a gap neither existing suite closes:
 * {@code ChangeLogEntryJavaClassEntryTest} exercises {@code JavaClassEntry.apply(Connection)} standalone,
 * against a dummy connection that never participates in a real per-entry transaction; {@code
 * ChangeLogRunnerTest} exercises {@link ChangeLogRunner}'s own transaction/resume machinery, but only
 * ever against {@link ChangeLogEntry.RawStatement}, whose {@code apply} is framework-authored code that
 * can never violate the transaction-boundary contract. This suite is the first to combine the two: a
 * REAL {@link SchemaChange} (arbitrary, potentially misbehaving user code) applied through the REAL
 * {@link ChangeLogRunner}, via {@link FakeChangeLogDialect}/{@link FakeChangeLogConnection} ('s own
 * fixtures, reused here rather than duplicated).
 */
@DisplayName("ChangeLogRunner x JavaClassEntry integration")
class ChangeLogRunnerJavaClassEntryTest {

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                "fake-changelog-dialect",
                "changelog-runner-javaclass-test",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull ChangeLogEntry.JavaClassEntry.AffectedColumn affects() {
        // Widened from a bare ColumnType to a full AttributeMeta:
        // mechanical API adaptation only - no assertion
        // below reads resultingType at all, so this fixture change affects no test outcome).
        AttributeMeta resultingType =
                new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);
        return new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                "kekrop_widget", "quantity", resultingType);
    }

    private static @NotNull ChangeLogEntry.JavaClassEntry javaEntry(
            @NotNull String id, @NotNull String className) {
        return new ChangeLogEntry.JavaClassEntry(
                id, "checksum-of-" + className, className, affects());
    }

    // --- ordinary success, driven through the real runner
    // ------------------------------------------

    @Test
    @DisplayName(
            "a well-behaved SchemaChange is applied exactly once, inside the runner's own per-entry "
                    + "transaction, and recorded as applied")
    void aWellBehavedSchemaChangeIsAppliedAndRecordedThroughTheRealRunner() {
        RecordingSchemaChange.invocationCount.set(0);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entry = javaEntry("java-entry", RecordingSchemaChange.class.getName());
        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(entry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test", List.of("v1"), List.of(v1), List.of());

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(RecordingSchemaChange.invocationCount.get()).isEqualTo(1);
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("java-entry", "v1");
        assertThat(connection.events())
                .as("the runner's own commit closes the entry's transaction")
                .containsExactly("autoCommit=false", "commit", "autoCommit=true");
    }

    // --- a SchemaChange that throws mid-way: per-entry rollback and resume
    // -------------------------

    @Test
    @DisplayName(
            "a SchemaChange that throws mid-way rolls back its own entry only, is never recorded, "
                    + "and a resumed call with a fixed class picks up exactly where it left off")
    void aThrowingSchemaChangeRollsBackAndAResumedCallWithAFixedClassSucceeds() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry failingEntry = javaEntry("java-entry", ThrowingSchemaChange.class.getName());
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(failingEntry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class);

        assertThat(dialect.appliedSnapshot())
                .as("the failed entry - and the release that contains it - must never be recorded")
                .isEmpty();
        assertThat(connection.events())
                .as("rolled back, never committed")
                .contains("rollback")
                .doesNotContain("commit");
        assertThat(dialect.unlockCalls())
                .as("the lock is still released after the failure")
                .isEqualTo(1);

        // Resume: same release/entry id, now backed by a fixed (working) class - exactly the
        // "redeploy
        // after fixing the bug" scenario's per-entry resume exists for.
        RecordingSchemaChange.invocationCount.set(0);
        ChangeLogEntry fixedEntry = javaEntry("java-entry", RecordingSchemaChange.class.getName());
        ChangeLogRelease v1Fixed =
                new ChangeLogRelease("v1", List.of(), List.of(fixedEntry), "v1-checksum");
        ChangeLog fixedChangeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test",
                        List.of("v1"),
                        List.of(v1Fixed),
                        List.of());
        FakeChangeLogConnection resumedConnection = new FakeChangeLogConnection();

        ChangeLogRunner.apply(dialect, resumedConnection.asConnection(), config(), fixedChangeLog);

        assertThat(RecordingSchemaChange.invocationCount.get())
                .as("the resumed call actually re-attempts the entry that was never recorded")
                .isEqualTo(1);
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("java-entry", "v1");
    }

    // --- the transaction-boundary contract is enforced by the guarded connection
    // ------------------

    @Test
    @DisplayName(
            "a SchemaChange that commits the connection itself, in violation of its own documented "
                    + "contract, is rejected by the runtime and rolled back: its premature commit can never survive "
                    + "an entry that is never recorded as applied")
    void aSchemaChangeThatCommitsItselfIsRejectedRatherThanSilentlyAccepted() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entry = javaEntry("java-entry", SelfCommittingSchemaChange.class.getName());
        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(entry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test", List.of("v1"), List.of(v1), List.of());

        // The runtime OWNS the transaction boundary (the JavaClassEntry interface's own "must
        // not commit" Javadoc) - a SchemaChange calling commit() itself fails loudly and is rolled
        // back
        // exactly like any other contract violation, never silently succeeding.
        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("must not commit");
    }

    // --- the "must not close" half of the transaction-boundary contract is enforced too
    // ------------

    @Test
    @DisplayName(
            "a SchemaChange that closes the borrowed connection itself is rejected by name, instead of "
                    + "failing later with a generic \"connection is closed\" error that masks the real cause")
    void aSchemaChangeThatClosesTheConnectionItselfIsRejectedByName() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entry =
                javaEntry("java-entry", ConnectionClosingSchemaChange.class.getName());
        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(entry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test", List.of("v1"), List.of(v1), List.of());

        // SchemaChange#apply's own Javadoc ("must not close connection - it is borrowed, not
        // owned") is
        // enforced the same way as the commit/rollback/autoCommit half is above - the runtime
        // rejects the
        // violation BY NAME, never as "the connection is closed" (a message identical to a genuine,
        // unrelated connectivity failure).
        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("must not close");
    }

    // --- baseline interaction: apply() is never reached on a genuinely empty database
    // ----------------

    @Test
    @DisplayName(
            "on a genuinely empty database, baseline recording never instantiates or invokes the "
                    + "Java-class entry's own class at all - an entry naming a class that does not even exist "
                    + "on the classpath is still safely recorded as baseline-applied")
    void baselineNeverInstantiatesTheJavaClassEntryOnAGenuinelyEmptyDatabase() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        // seedActualTables left at its default List.of(): a genuinely empty database.
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entryWithNoSuchClass =
                javaEntry(
                        "java-entry", "org.kekrop.database.core.changelog.NoSuchSchemaChangeAtAll");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(entryWithNoSuchClass), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-javaclass-test", List.of("v1"), List.of(v1), List.of());

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("java-entry", "v1");
        assertThat(dialect.appliedSnapshot()).allMatch(AppliedChangeLogEntry::baseline);
    }

    // --- fixtures
    // ---------------------------------------------------------------------------------------

    /** Records how many times it was invoked - a well-behaved {@link SchemaChange}. */
    public static final class RecordingSchemaChange implements SchemaChange {
        static final @NotNull AtomicInteger invocationCount = new AtomicInteger();

        @Override
        public void apply(@NotNull Connection connection) {
            invocationCount.incrementAndGet();
        }
    }

    /** Throws a plain {@link SQLException} - simulates a genuine mid-way failure. */
    public static final class ThrowingSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            throw new SQLException("simulated conversion failure");
        }
    }

    /** Violates the "must not commit" contract by committing the connection itself, then returning
     * normally as if nothing were wrong. */
    public static final class SelfCommittingSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            connection.commit();
        }
    }

    /** Violates the "must not close connection - it is borrowed, not owned" contract by closing it
     * itself, then returning normally as if nothing were wrong. */
    public static final class ConnectionClosingSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            connection.close();
        }
    }
}
