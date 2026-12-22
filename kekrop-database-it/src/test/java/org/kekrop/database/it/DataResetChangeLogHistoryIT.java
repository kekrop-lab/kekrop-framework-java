package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogRegistry;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The change-log history table is never emptied by the reset between tests. Emptied, it would leave a
 * built schema with an empty history, and the next open would run the change-log entry against a schema
 * that is already reconciled; the entry here counts its runs, so that is observable.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DataResetChangeLogHistoryIT {

    private static final String NAME = "kekrop-it-datareset-changelog";
    private static final String PREFIX = "drhist_";
    private static final String HISTORY = PREFIX + "schema_history";

    /** Runs of the change-log entry; the entry is a baseline on the first open and must never run. */
    private static final AtomicInteger ENTRY_RUNS = new AtomicInteger();

    /** The entry the registered change log holds; counts its runs. */
    public static final class CountingChange implements SchemaChange {

        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            ENTRY_RUNS.incrementAndGet();
        }
    }

    static {
        ChangeLogRegistry.register(
                new ChangeLog(
                        NAME,
                        List.of(),
                        List.of(),
                        List.of(
                                new ChangeLogEntry.JavaClassEntry(
                                        "counting-change",
                                        "checksum-1",
                                        CountingChange.class.getName(),
                                        new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                                                DataResetItSupport.ENTITY,
                                                "code",
                                                new AttributeMeta(
                                                        "code",
                                                        ColumnType.STRING,
                                                        64,
                                                        -1,
                                                        -1,
                                                        false,
                                                        null))))));
    }

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = DataResetItSupport.fixture(NAME, PREFIX);

    private static List<String> historyOfTestOne;

    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @Order(1)
    void firstOpenRecordsTheHistoryAndRunsNoEntry(KekropDatabase database) {
        historyOfTestOne = DataResetItSupport.historyRows(database, HISTORY);

        assertThat(historyOfTestOne).as("the baseline recorded the entry").isNotEmpty();
        assertThat(ENTRY_RUNS).hasValue(0);
    }

    // Pins DATABASE-TESTKIT-DATARESET-2
    // Pins DATABASE-TESTKIT-DATARESET-1
    @Test
    @Order(2)
    void historyRowsSurviveTheResetAndNoChangeLogEntryRuns(KekropDatabase database) {
        assertThat(historyOfTestOne).as("test 1 must have run").isNotEmpty();

        List<String> history = DataResetItSupport.historyRows(database, HISTORY);

        assertThat(history)
                .as("the history table is the same after the reset")
                .isEqualTo(historyOfTestOne);
        assertThat(ENTRY_RUNS)
                .as("no change-log entry ran against the reconciled schema")
                .hasValue(0);
    }

    // Pins DATABASE-TESTKIT-DATARESET-2
    @Test
    @Order(3)
    void historyRowsSurviveEveryFollowingTestToo(KekropDatabase database) {
        assertThat(historyOfTestOne).as("test 1 must have run").isNotEmpty();

        assertThat(DataResetItSupport.historyRows(database, HISTORY)).isEqualTo(historyOfTestOne);
        assertThat(ENTRY_RUNS).hasValue(0);
    }
}
