package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogRelease;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.schema.SchemaReconciler;
import org.kekrop.database.postgres.PostgresDialect;
import org.kekrop.database.testkit.ConnectionSettings;

/**
 * Live-database coverage of {@link ChangeLogRunner} against real PostgreSQL (facts {@code DATABASE-CORE-EVOLUTION-5} and {@code DATABASE-CORE-RUNNER-2}, round 2 rework): the
 * history table is actually created, the advisory lock is actually taken/released (repeat calls do not
 * deadlock), an entry actually runs its own DDL, two genuinely CONCURRENT callers (two separate physical
 * connections/sessions) apply every entry exactly once, and the history table survives {@link
 * SchemaReconciler}'s own orphan-table dropping.
 */
@ExtendWith(PostgresItExtension.class)
class ChangeLogRunnerIT {

    private static final @NotNull PostgresDialect DIALECT = new PostgresDialect();

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "changelog-runner-it",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull KekropDatabaseConfig configWithPrefix(
            @NotNull String prefix, boolean schemaDropOrphans) {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "changelog-runner-it",
                prefix,
                1,
                schemaDropOrphans,
                SchemaChangesMode.AUTO);
    }

    /** A {@link ChangeLogEntry.RawStatement} whose own effect is a plain {@code CREATE TABLE}, proving
     * {@link ChangeLogEntry#apply} actually runs against the live connection, in the entry's own
     * transaction. */
    private static @NotNull ChangeLogEntry createTableEntry(
            @NotNull String id, @NotNull String checksum, @NotNull String tableName) {
        return new ChangeLogEntry.RawStatement(
                id, checksum, "CREATE TABLE " + tableName + " (id int)");
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String tableName)
            throws SQLException {
        String sql = "SELECT 1 FROM pg_catalog.pg_class WHERE relname = ? AND relkind = 'r'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static int historyRowCount(@NotNull Connection connection, @NotNull String id)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT COUNT(*) FROM schema_history WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    /**
     * {@link PostgresItExtension} resets each test method onto a genuinely empty schema, so a test's own
     * FIRST {@link ChangeLogRunner#apply} call would otherwise always hit the baseline path (an empty database with no framework tables never actually runs entry SQL — it is fast-forward
     * marked applied instead). A test that wants to prove real entry DDL execution runs this first, to
     * make the schema non-empty before that first {@code apply} call.
     */
    private static void seedNonBaselineMarker(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE non_baseline_marker (id int)");
        }
    }

    @Test
    void appliesAReleaseAndCurrentEntryThenNoOpsOnASecondCallWithNothingNew(Connection connection)
            throws SQLException {
        seedNonBaselineMarker(connection);
        ChangeLogEntry releaseEntry =
                createTableEntry("create-release-table", "c1", "changelog_release_marker");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(releaseEntry), "v1-checksum");
        ChangeLogEntry currentEntry =
                createTableEntry("create-current-table", "c2", "changelog_current_marker");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-it", List.of("v1"), List.of(v1), List.of(currentEntry));

        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);

        assertThat(tableExists(connection, "changelog_release_marker")).isTrue();
        assertThat(tableExists(connection, "changelog_current_marker")).isTrue();
        assertThat(tableExists(connection, "schema_history"))
                .as(
                        "the history table itself (config() carries an empty tableNamePrefix, so its "
                                + "physical name has no prefix either), created by ensureChangeLogHistoryTable")
                .isTrue();

        // A second call against the SAME already-applied history must not deadlock (the advisory
        // lock is
        // released after the first call) and must not try to recreate either marker table (the
        // entry
        // loop would fail with "already exists" if either were re-applied).
        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);
    }

    @Test
    void aNewCurrentEntryAddedSinceTheFirstOpenIsAppliedOnTheSecondWithoutReapplyingTheFirst(
            Connection connection) throws SQLException {
        seedNonBaselineMarker(connection);
        ChangeLogEntry firstEntry =
                createTableEntry("first-current-entry", "c1", "changelog_first_marker");
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog("changelog-runner-it", List.of(), List.of(), List.of(firstEntry)));
        assertThat(tableExists(connection, "changelog_first_marker")).isTrue();

        ChangeLogEntry secondEntry =
                createTableEntry("second-current-entry", "c2", "changelog_second_marker");
        // firstEntry supplied again, unchanged (same id/checksum) - must be recognized as already
        // applied
        // and NOT re-run (its own CREATE TABLE would fail with "already exists" otherwise).
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog(
                        "changelog-runner-it",
                        List.of(),
                        List.of(),
                        List.of(firstEntry, secondEntry)));

        assertThat(tableExists(connection, "changelog_second_marker")).isTrue();
    }

    @Test
    void aChangedChecksumOnAnAlreadyAppliedEntryFailsOnTheSecondOpen(Connection connection)
            throws SQLException {
        seedNonBaselineMarker(connection);
        ChangeLogEntry original =
                createTableEntry("mutating-entry", "original-checksum", "changelog_mutated_marker");
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog("changelog-runner-it", List.of(), List.of(), List.of(original)));

        ChangeLogEntry mutated =
                createTableEntry(
                        "mutating-entry", "different-checksum", "changelog_mutated_marker");
        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(
                                DIALECT,
                                connection,
                                config(),
                                new ChangeLog(
                                        "changelog-runner-it",
                                        List.of(),
                                        List.of(),
                                        List.of(mutated))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("mutating-entry");
    }

    @Test
    void concurrentOpensApplyEachEntryExactlyOnce() throws Exception {
        // Two genuinely separate physical connections/sessions - the same shape two independently
        // starting application instances would use - so the PostgreSQL session-scoped advisory lock
        // actually has two sessions to arbitrate between, unlike two calls sharing one connection.
        ConnectionSettings settings = ItDatabaseSettings.resolve();
        ChangeLogEntry sharedEntry =
                createTableEntry("concurrent-entry", "c1", "changelog_concurrent_marker");
        ChangeLog changeLog =
                new ChangeLog("changelog-runner-it", List.of(), List.of(), List.of(sharedEntry));

        try (ExecutorService executor = Executors.newFixedThreadPool(2);
                Connection connectionA = settings.openConnection();
                Connection connectionB = settings.openConnection()) {
            seedNonBaselineMarker(connectionA);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<?> taskA = executor.submit(applyTask(connectionA, changeLog, ready, go));
            Future<?> taskB = executor.submit(applyTask(connectionB, changeLog, ready, go));
            assertThat(ready.await(10, TimeUnit.SECONDS))
                    .as("both threads reached the starting line")
                    .isTrue();
            go.countDown();
            // Propagates either task's own exception, if any - a genuine failure (e.g. a
            // duplicate-table
            // error) must fail this test, not be silently swallowed by Future#get's own timeout
            // ignoring.
            taskA.get(30, TimeUnit.SECONDS);
            taskB.get(30, TimeUnit.SECONDS);

            assertThat(tableExists(connectionA, "changelog_concurrent_marker")).isTrue();
            assertThat(historyRowCount(connectionA, "concurrent-entry"))
                    .as("exactly one history row - the entry itself ran exactly once")
                    .isEqualTo(1);
        }
    }

    private static @NotNull Runnable applyTask(
            @NotNull Connection connection,
            @NotNull ChangeLog changeLog,
            @NotNull CountDownLatch ready,
            @NotNull CountDownLatch go) {
        return () -> {
            ready.countDown();
            try {
                go.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
            ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);
        };
    }

    @Test
    void historyTableSurvivesOrphanTableDropping(Connection connection) throws SQLException {
        ChangeLogEntry entry =
                createTableEntry("orphan-survival-entry", "c1", "changelog_orphan_survival_marker");
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog("changelog-runner-it", List.of(), List.of(), List.of(entry)));
        assertThat(tableExists(connection, "schema_history")).isTrue();

        // schemaDropOrphans = true (config()'s own 7th argument), and the history table is
        // registered
        // nowhere in EntityRegistry - without the alwaysKnownPhysicalNames protection, an ordinary
        // reconcile() would plan it as an orphan and drop it on this very call.
        SchemaReconciler.reconcile(DIALECT, connection, config(), Set.of("schema_history"));

        assertThat(tableExists(connection, "schema_history"))
                .as(
                        "SchemaReconciler.reconcile's alwaysKnownPhysicalNames must protect the history table "
                                + "from orphan-table dropping regardless of schemaDropOrphans")
                .isTrue();
    }

    /**
     * {@link #historyTableSurvivesOrphanTableDropping} above uses an EMPTY {@code tableNamePrefix}, under
     * which {@code SchemaReconciler}'s own already disables orphan-table dropping outright
     * (an empty prefix leaves no ownership marker) — so that test's own "without the alwaysKnownPhysicalNames
     * protection, an ordinary reconcile would plan it as an orphan and drop it" claim is never actually
     * exercised: orphan-table dropping never even runs in that configuration, regardless of the
     * protection. This test uses a NON-EMPTY prefix with {@code schemaDropOrphans = true} — the one
     * combination under which orphan-table dropping is genuinely active — to prove the protection itself,
     * not merely a configuration where it is moot.
     */
    @Test
    void historyTableSurvivesOrphanTableDroppingWithANonEmptyPrefixAndDropOrphansEnabled(
            Connection connection) throws SQLException {
        KekropDatabaseConfig config = configWithPrefix("kekrop_", true);
        ChangeLogEntry entry =
                createTableEntry(
                        "orphan-survival-prefixed-entry",
                        "c1",
                        "changelog_orphan_survival_prefixed_marker");
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config,
                new ChangeLog("changelog-runner-it", List.of(), List.of(), List.of(entry)));
        assertThat(tableExists(connection, "kekrop_schema_history"))
                .as("the prefixed history table's own physical name")
                .isTrue();

        // schemaDropOrphans = true AND a non-empty prefix - orphan-table dropping is genuinely
        // active
        // here (unlike the empty-prefix test above), so this is the one configuration that actually
        // exercises alwaysKnownPhysicalNames rather than being saved by's own empty-prefix
        // short-circuit.
        SchemaReconciler.reconcile(DIALECT, connection, config, Set.of("kekrop_schema_history"));

        assertThat(tableExists(connection, "kekrop_schema_history"))
                .as(
                        "the history table must survive orphan-table dropping under a genuinely active "
                                + "drop-orphans policy with a non-empty prefix, not only when dropping is already "
                                + "disabled by the empty-prefix rule")
                .isTrue();
    }

    /**
     * A genuinely empty database (zero tables at all, not merely no history rows) hits the baseline path
     * against a REAL server, not only {@code ChangeLogRunnerTest}'s in-memory fakes: proves
     * introspection genuinely sees nothing under the configured prefix before the history table itself is
     * created, so the table {@link org.kekrop.database.core.dialect.Dialect#ensureChangeLogHistoryTable
     * ensureChangeLogHistoryTable} is about to create never counts against its own baseline check.
     */
    @Test
    void baselinesAGenuinelyEmptyRealDatabaseWithoutRunningAnyEntrySql(Connection connection)
            throws SQLException {
        ChangeLogEntry releaseEntry =
                createTableEntry("baseline-release-entry", "c1", "changelog_baseline_release");
        ChangeLogRelease v1 =
                new ChangeLogRelease("v1", List.of(), List.of(releaseEntry), "v1-checksum");
        ChangeLogEntry currentEntry =
                createTableEntry("baseline-current-entry", "c2", "changelog_baseline_current");
        ChangeLog changeLog =
                new ChangeLog(
                        "changelog-runner-it", List.of("v1"), List.of(v1), List.of(currentEntry));

        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);

        assertThat(tableExists(connection, "changelog_baseline_release"))
                .as("baseline never actually runs entry DDL - neither marker table exists")
                .isFalse();
        assertThat(tableExists(connection, "changelog_baseline_current")).isFalse();
        assertThat(tableExists(connection, "schema_history")).isTrue();
        assertThat(historyRowCount(connection, "v1")).isEqualTo(1);
        assertThat(historyRowCount(connection, "baseline-release-entry")).isEqualTo(1);
        assertThat(historyRowCount(connection, "baseline-current-entry")).isEqualTo(1);
    }
}
