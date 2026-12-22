package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

// Pins DATABASE-CORE-DECLARATIVE-6, DATABASE-CORE-RUNNER-3, DATABASE-CORE-RUNNER-5,
// DATABASE-CORE-RUNNER-7,
// DATABASE-CORE-RUNNER-10, DATABASE-CORE-RUNNER-11.
/**
 * Bucket-A contract oracle for {@link ChangeLogRunner}:
 * the baseline path, the DAG walk's topological ordering (including the hotfix case and a
 * deterministic merge node), the divergence and checksum fail-fast checks at both granularities, and
 * partial-failure resume — driven entirely against {@link FakeChangeLogDialect} and {@link
 * FakeChangeLogConnection}, never a real database (that end-to-end proof, plus concurrent-open dedup and
 * orphan-table survival, is {@code kekrop-database-it}'s {@code ChangeLogRunnerIT}).
 */
@DisplayName("ChangeLogRunner contract")
class ChangeLogRunnerTest {

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                "fake-changelog-dialect",
                "changelog-runner-test",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull ChangeLogEntry.RawStatement entry(
            @NotNull String id, @NotNull String checksum, @NotNull String sql) {
        return new ChangeLogEntry.RawStatement(id, checksum, sql);
    }

    // --- baseline -----------------------------------------------------------------------

    @Test
    @DisplayName(
            "an empty database (no history, no framework tables) is baselined: every ancestry "
                    + "release/entry and every current entry is recorded applied, but no entry SQL is actually run")
    void baselinesAnEmptyDatabaseWithoutRunningAnyEntrySql() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        // seedActualTables left at its default List.of(): "no framework tables" holds.
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry v1Entry = entry("v1-entry", "c1", "CREATE TABLE v1_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(v1Entry), "v1-checksum");
        ChangeLogEntry currentEntry = entry("current-entry", "c2", "CREATE TABLE current_marker()");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-test", List.of("v1"), List.of(v1), List.of(currentEntry));

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(connection.executedSql())
                .as(
                        "baseline never actually runs entry SQL - the schema comes straight from the model")
                .isEmpty();

        List<AppliedChangeLogEntry> applied = dialect.appliedSnapshot();
        assertThat(applied)
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("v1-entry", "v1", "current-entry");
        assertThat(applied).allMatch(AppliedChangeLogEntry::baseline);
        assertThat(dialect.ensureTableCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "a database that already has a framework table (but no history yet) is NOT baselined")
    void notBaselinedWhenAFrameworkTableAlreadyExistsWithNoHistoryYet() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry v1Entry = entry("v1-entry", "c1", "CREATE TABLE v1_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(v1Entry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(connection.executedSql())
                .as("the ordinary (non-baseline) path actually runs the entry's own SQL")
                .containsExactly("CREATE TABLE v1_marker()");
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::baseline)
                .containsOnly(false);
    }

    @Test
    @DisplayName(
            "a second open() against a database that is STILL genuinely empty (no entity/model "
                    + "tables at all) other than its own not-yet-populated history table — created by an earlier "
                    + "open() whose change log had nothing to record yet — is wrongly NOT baselined, and a "
                    + "migration entry that assumes a pre-existing shape is actually executed against a database "
                    + "that never had that shape")
    void aSecondOpenIsWronglyNotBaselinedMerelyBecauseItsOwnEmptyHistoryTableNowExists() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        // seedActualTables left at its default List.of(): the FIRST open() sees a truly empty
        // database.
        FakeChangeLogConnection firstConnection = new FakeChangeLogConnection();

        // First open(): the change log is still completely empty (this project has not declared its
        // first release/entry yet) - baseline correctly triggers, but there is nothing to record,
        // so it
        // leaves the just-created history table with ZERO rows.
        ChangeLogRunner.apply(
                dialect,
                firstConnection.asConnection(),
                config(),
                new ChangeLog("changelog-runner-test", List.of(), List.of(), List.of()));
        assertThat(dialect.appliedSnapshot()).isEmpty();

        // What a real Dialect.introspect() would now report on a SECOND open(): the history table
        // itself
        // physically exists (created above), even though the database is otherwise exactly as empty
        // as
        // before - e.g. a raw-lane-only application ('s own "no framework tables" is meant to
        // ask whether the MODEL was ever built here, not whether the change-log's own bookkeeping
        // artifact happens to exist).
        dialect.seedActualTables(
                List.of(FakeChangeLogDialect.arbitraryActualTable("schema_history")));

        // This project's very first migration entry is now declared - by construction it only makes
        // sense
        // against a pre-existing shape (as every real declarative operation, e.g. a future
        // rename/drop,
        // necessarily would), so it must never be run for real against a database that never had
        // that
        // shape - exists precisely to skip running it here.
        ChangeLogEntry firstRealEntry =
                entry(
                        "first-real-entry",
                        "c1",
                        "ALTER TABLE nonexistent_table RENAME COLUMN old_name TO new_name");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(firstRealEntry), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());
        FakeChangeLogConnection secondConnection = new FakeChangeLogConnection();

        ChangeLogRunner.apply(dialect, secondConnection.asConnection(), config(), changeLog);

        assertThat(secondConnection.executedSql())
                .as(
                        "a database holding nothing but its own not-yet-populated history table "
                                + "is still genuinely empty and must be baselined, never made to actually run an "
                                + "entry that assumes a pre-existing shape it was never given")
                .isEmpty();
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::baseline)
                .containsOnly(true);
    }

    // --- the DAG walk
    // ----------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "hotfix case: DB at v0.18, artifact head v0.19.1 whose parent is v0.19.0 (parent v0.18) "
                    + "-> applies v0.19.0 then v0.19.1, never touches v0.20.0")
    void hotfixCaseAppliesOnlyTheArtifactsOwnAncestryNeverADescendantRelease() {
        AppliedChangeLogEntry v018Applied =
                new AppliedChangeLogEntry("v0.18", "v018-checksum", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(v018Applied));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogRelease v018 =
                new ChangeLogRelease("v0.18", List.of(), List.of(), "v018-checksum");
        ChangeLogEntry v0190Entry = entry("v0190-entry", "c1", "CREATE TABLE v0190_marker()");
        ChangeLogRelease v0190 =
                new ChangeLogRelease(
                        "v0.19.0", List.of("v0.18"), List.of(v0190Entry), "v0190-checksum");
        ChangeLogEntry v0191Entry = entry("v0191-entry", "c2", "CREATE TABLE v0191_marker()");
        ChangeLogRelease v0191 =
                new ChangeLogRelease(
                        "v0.19.1", List.of("v0.19.0"), List.of(v0191Entry), "v0191-checksum");
        ChangeLogEntry v020Entry = entry("v020-entry", "c3", "CREATE TABLE v020_marker()");
        ChangeLogRelease v020 =
                new ChangeLogRelease(
                        "v0.20.0", List.of("v0.19.1"), List.of(v020Entry), "v020-checksum");

        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-test",
                        List.of("v0.19.1"),
                        List.of(v018, v0190, v0191, v020),
                        List.of());

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(connection.executedSql())
                .as(
                        "v0.18 already applied (skipped); v0.19.0 then v0.19.1 applied; v0.20.0 is a "
                                + "descendant of the head, never reached by the backward-only walk")
                .containsExactly("CREATE TABLE v0190_marker()", "CREATE TABLE v0191_marker()");
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .doesNotContain("v020-entry", "v0.20.0");
    }

    @Test
    @DisplayName(
            "a merge node with two parents is applied in the parents' own declared order, "
                    + "deterministically")
    void mergeNodeWithTwoParentsAppliesInDeclaredOrderDeterministically() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry aEntry = entry("a-entry", "ca", "CREATE TABLE a_marker()");
        ChangeLogRelease a = new ChangeLogRelease("a", List.of(), List.of(aEntry), "a-checksum");
        ChangeLogEntry bEntry = entry("b-entry", "cb", "CREATE TABLE b_marker()");
        ChangeLogRelease b = new ChangeLogRelease("b", List.of(), List.of(bEntry), "b-checksum");
        ChangeLogEntry cEntry = entry("c-entry", "cc", "CREATE TABLE c_marker()");
        ChangeLogRelease c =
                new ChangeLogRelease("c", List.of("a", "b"), List.of(cEntry), "c-checksum");

        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("c"), List.of(a, b, c), List.of());

        ChangeLogRunner.apply(dialect, connection.asConnection(), config(), changeLog);

        assertThat(connection.executedSql())
                .as(
                        "c's own after=[a,b] declares a before b - the walk visits parents in that order")
                .containsExactly(
                        "CREATE TABLE a_marker()",
                        "CREATE TABLE b_marker()",
                        "CREATE TABLE c_marker()");
    }

    @Test
    @DisplayName(
            "a release the database already holds applied, but that is outside the artifact's own "
                    + "'after' ancestry, fails startup naming that release — kept in the full release history "
                    + "('all release files are kept forever'), merely unreachable from this head")
    void failsWhenTheDatabaseHoldsAnAppliedReleaseOutsideTheArtifactsOwnHistory() {
        AppliedChangeLogEntry fromAnotherLine =
                new AppliedChangeLogEntry("v1.9-hotfix", "c", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(fromAnotherLine));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(), "v1-checksum");
        ChangeLogRelease v2 = new ChangeLogRelease("v2", List.of("v1"), List.of(), "v2-checksum");
        // Kept in the full history (byId), but unreachable backward from head "v2": v1 -> v2, never
        // touching v1.9-hotfix's own line at all.
        ChangeLogRelease hotfix = new ChangeLogRelease("v1.9-hotfix", List.of(), List.of(), "c");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-test", List.of("v2"), List.of(v1, v2, hotfix), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("v1.9-hotfix")
                .hasMessageContaining("deploy a version that includes it");
    }

    @Test
    @DisplayName(
            "a divergence failure touches nothing: no entry SQL runs (not even for a release/current "
                    + "entry that would otherwise be perfectly applicable) and no new history row is recorded")
    void aDivergenceFailureLeavesTheDatabaseCompletelyUntouched() {
        AppliedChangeLogEntry fromAnotherLine =
                new AppliedChangeLogEntry("v1.9-hotfix", "c", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(fromAnotherLine));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry v1Entry = entry("v1-entry", "c1", "CREATE TABLE v1_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(v1Entry), "v1-checksum");
        ChangeLogRelease hotfix = new ChangeLogRelease("v1.9-hotfix", List.of(), List.of(), "c");
        ChangeLogEntry currentEntry = entry("current-entry", "c2", "CREATE TABLE current_marker()");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-test",
                        List.of("v1"),
                        List.of(v1, hotfix),
                        List.of(currentEntry));

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("v1.9-hotfix");

        assertThat(connection.executedSql())
                .as(
                        "neither v1's own entry nor the pending current entry ever ran - the divergence check "
                                + "runs before the ancestry/current loop, its own 'data is never touched'")
                .isEmpty();
        assertThat(dialect.appliedSnapshot())
                .as("only the originally-seeded row survives - nothing new was recorded")
                .containsExactly(fromAnotherLine);
    }

    @Test
    @DisplayName(
            "a cycle in the supplied release history fails startup rather than looping forever")
    void failsOnACycleInTheReleaseHistory() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogRelease a = new ChangeLogRelease("a", List.of("b"), List.of(), "ca");
        ChangeLogRelease b = new ChangeLogRelease("b", List.of("a"), List.of(), "cb");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("a"), List.of(a, b), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("cycle");
    }

    // --- checksum verification -----------------------------------------------------

    @Test
    @DisplayName(
            "a changed checksum on an already-applied RELEASE (its own row already recorded) fails "
                    + "startup, naming the release, and its entries are never re-touched")
    void failsOnAChecksumMismatchAgainstAnAlreadyAppliedRelease() {
        AppliedChangeLogEntry releaseRow =
                new AppliedChangeLogEntry("v1", "old-release-checksum", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(releaseRow));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry v1Entry = entry("v1-entry", "c1", "CREATE TABLE v1_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(v1Entry), "new-release-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("v1")
                .hasMessageContaining("old-release-checksum")
                .hasMessageContaining("new-release-checksum");
        assertThat(connection.executedSql()).isEmpty();
    }

    @Test
    @DisplayName(
            "a changed checksum on an already-applied ENTRY (within a not-yet-fully-applied release) "
                    + "fails startup, naming the entry")
    void failsOnAChecksumMismatchAgainstAnAlreadyAppliedEntry() {
        AppliedChangeLogEntry entryRow =
                new AppliedChangeLogEntry("v1-entry-1", "old-entry-checksum", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(entryRow));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entry1 =
                entry("v1-entry-1", "new-entry-checksum", "CREATE TABLE v1_e1_marker()");
        ChangeLogEntry entry2 = entry("v1-entry-2", "c2", "CREATE TABLE v1_e2_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(entry1, entry2), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("v1-entry-1")
                .hasMessageContaining("old-entry-checksum")
                .hasMessageContaining("new-entry-checksum");
        assertThat(connection.executedSql())
                .as("entry2 never reached - entry1's own checksum mismatch fails before it")
                .isEmpty();
    }

    // --- partial-failure resume --------------------------------------------------------

    @Test
    @DisplayName(
            "a failure inside one entry rolls back that entry only; a resumed call applies only the "
                    + "remaining entries, never re-running the one that already succeeded")
    void aPartialFailureResumesFromExactlyTheFailedEntry() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();
        connection.failSqlWith("CREATE TABLE v1_e2_marker()");

        ChangeLogEntry entry1 = entry("v1-entry-1", "c1", "CREATE TABLE v1_e1_marker()");
        ChangeLogEntry entry2 = entry("v1-entry-2", "c2", "CREATE TABLE v1_e2_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(entry1, entry2), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .as(
                        "entry1 committed; entry2 rolled back, never recorded; the release itself never "
                                + "recorded either")
                .containsExactly("v1-entry-1");
        assertThat(dialect.unlockCalls())
                .as("the lock must still be released even though application failed")
                .isEqualTo(1);

        // Resume: a fresh connection (an ordinary new open()) whose own failSqlWith set is empty,
        // so
        // entry2's SQL succeeds this time.
        FakeChangeLogConnection resumedConnection = new FakeChangeLogConnection();
        ChangeLogRunner.apply(dialect, resumedConnection.asConnection(), config(), changeLog);

        assertThat(resumedConnection.executedSql())
                .as("only entry2 is re-attempted - entry1 is already recorded and skipped")
                .containsExactly("CREATE TABLE v1_e2_marker()");
        assertThat(dialect.appliedSnapshot())
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("v1-entry-1", "v1-entry-2", "v1");
    }

    // --- lock lifecycle
    // --------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "a lock-acquisition failure never reaches the history table at all, and is wrapped as a "
                    + "KekropDatabaseException")
    void aLockAcquisitionFailurePropagatesWithoutTouchingTheHistoryTable() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        FakeChangeLogConnection connection = new FakeChangeLogConnection();
        SQLException failure = new SQLException("lock unavailable");
        dialect.failNextLockWith(failure);

        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of(), List.of(), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCause(failure);

        assertThat(dialect.ensureTableCalls()).isZero();
        assertThat(dialect.unlockCalls()).as("never acquired, so never released").isZero();
    }

    @Test
    @DisplayName(
            "the lock is still released when the divergence check itself fails (a release applied "
                    + "outside this artifact's own history) — the failure never leaves the lock held")
    void theLockIsReleasedOnADivergenceFailure() {
        AppliedChangeLogEntry fromAnotherLine =
                new AppliedChangeLogEntry("v1.9-hotfix", "c", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(fromAnotherLine));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(), "v1-checksum");
        // "v1.9-hotfix" is kept in the full release history ("all release files are kept
        // forever") but unreachable backward from head "v1" - this is what makes it a genuine
        // divergence,
        // not merely an unknown id (see ChangeLogRunner#ancestryInOrder: an applied id outside byId
        // is
        // never even considered a divergence candidate at all).
        ChangeLogRelease hotfix = new ChangeLogRelease("v1.9-hotfix", List.of(), List.of(), "c");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-test", List.of("v1"), List.of(v1, hotfix), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(dialect.lockCalls()).isEqualTo(1);
        assertThat(dialect.unlockCalls())
                .as(
                        "the lock must be released even though the divergence check failed before any entry ran")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("the lock is still released when the supplied release history contains a cycle")
    void theLockIsReleasedOnACycleFailure() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogRelease a = new ChangeLogRelease("a", List.of("b"), List.of(), "ca");
        ChangeLogRelease b = new ChangeLogRelease("b", List.of("a"), List.of(), "cb");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("a"), List.of(a, b), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(dialect.unlockCalls())
                .as(
                        "the lock must be released even though the cycle check failed before any entry ran")
                .isEqualTo(1);
    }

    @Test
    @DisplayName(
            "the lock is still released when a checksum mismatch is found on an already-applied release")
    void theLockIsReleasedOnAChecksumMismatchFailure() {
        AppliedChangeLogEntry releaseRow =
                new AppliedChangeLogEntry("v1", "old-release-checksum", Instant.EPOCH, false);
        FakeChangeLogDialect dialect = new FakeChangeLogDialect(List.of(releaseRow));
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry v1Entry = entry("v1-entry", "c1", "CREATE TABLE v1_marker()");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(v1Entry), "new-release-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(dialect.unlockCalls())
                .as("the lock must be released even though the checksum verification failed")
                .isEqualTo(1);
    }

    // --- per-entry transaction / history-row atomicity --------------------------------

    @Test
    @DisplayName(
            "when recording the history row itself fails (after the entry's own DDL already ran), "
                    + "the entry's own work is rolled back and it is never recorded as applied — the DDL and its "
                    + "bookkeeping row are atomic, not merely sequential")
    void aHistoryRowInsertFailureRollsBackTheEntryItselfToo() {
        FakeChangeLogDialect dialect = new FakeChangeLogDialect();
        dialect.seedActualTables(List.of(FakeChangeLogDialect.arbitraryActualTable("kekrop_user")));
        dialect.failRecordFor("v1-entry-1");
        FakeChangeLogConnection connection = new FakeChangeLogConnection();

        ChangeLogEntry entry1 = entry("v1-entry-1", "c1", "CREATE TABLE v1_e1_marker()");
        ChangeLogRelease v1 = new ChangeLogRelease("v1", List.of(), List.of(entry1), "v1-checksum");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-test", List.of("v1"), List.of(v1), List.of());

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                dialect, connection.asConnection(), config(), changeLog))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(connection.events())
                .as(
                        "the entry's own DDL ran, then the history-row insert failed, then the whole "
                                + "transaction was rolled back - never committed")
                .contains("rollback")
                .doesNotContain("commit");
        assertThat(dialect.appliedSnapshot())
                .as(
                        "the entry must never be recorded as applied when its own history row failed to write")
                .isEmpty();
        assertThat(dialect.unlockCalls())
                .as("the lock must still be released even though the history-row write failed")
                .isEqualTo(1);
    }
}
