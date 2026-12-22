package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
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
 * Three test classes with two table-name prefixes run in sequence in one JVM against one database: the
 * first prefix, a second one, then the first key again. The schema record belongs to the key (URL, name,
 * prefix), but a reset covers the whole {@code public} schema, so the second class's reset touches the
 * first prefix's tables and history table. The first key, used again, must not trust its own earlier
 * record: it takes the full path and ends with a correct schema and history.
 */
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
class DataResetCrossPrefixIT {

    private static final String NAME_A = "kekrop-it-datareset-cross-a";
    private static final String NAME_B = "kekrop-it-datareset-cross-b";
    private static final String PREFIX_A = "drxa_";
    private static final String PREFIX_B = "drxb_";
    private static final String HISTORY_A = PREFIX_A + "schema_history";

    /** Runs of the first key's change-log entry; the entry is only ever a baseline. */
    private static final AtomicInteger ENTRY_RUNS = new AtomicInteger();

    /** The first key's change-log entry; counts its runs. */
    public static final class CountingChange implements SchemaChange {

        @Override
        public void apply(@NotNull java.sql.Connection connection) {
            ENTRY_RUNS.incrementAndGet();
        }
    }

    static {
        ChangeLogRegistry.register(
                new ChangeLog(
                        NAME_A,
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

    private static List<String> historyOfFirstClass;
    private static long oidAfterRebuild;

    @Nested
    @Order(1)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class FirstPrefix {

        @RegisterExtension
        static final KekropDatabaseExtension DATABASE =
                DataResetItSupport.fixture(NAME_A, PREFIX_A);

        // Pins DATABASE-TESTKIT-FIXTURE-14
        @Test
        @Order(1)
        void firstClassBuildsItsSchemaAndHistory(KekropDatabase database) {
            DataResetItSupport.insertAndReadId(database, PREFIX_A, "a");

            assertThat(DataResetItSupport.historyRows(database, HISTORY_A)).isNotEmpty();
        }

        // Pins DATABASE-TESTKIT-FIXTURE-15
        @Test
        @Order(2)
        void firstClassRecordsWhatItBuilt(KekropDatabase database) {
            historyOfFirstClass = DataResetItSupport.historyRows(database, HISTORY_A);

            assertThat(historyOfFirstClass).isNotEmpty();
        }
    }

    @Nested
    @Order(2)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class SecondPrefix {

        @RegisterExtension
        static final KekropDatabaseExtension DATABASE =
                DataResetItSupport.fixture(NAME_B, PREFIX_B);

        // Pins DATABASE-TESTKIT-FIXTURE-14
        @Test
        @Order(1)
        void secondKeyHasNoRecordSoItTakesTheFullPathAndOwnsTheWholeSchema() throws SQLException {
            assertThat(historyOfFirstClass).as("the first class must have run").isNotEmpty();

            assertThat(DataResetItSupport.tables(DATABASE))
                    .as(
                            "the full path emptied the schema of the first prefix and built the second one")
                    .contains(PREFIX_B + DataResetItSupport.ENTITY)
                    .doesNotContain(PREFIX_A + DataResetItSupport.ENTITY, HISTORY_A);
        }

        // Pins DATABASE-TESTKIT-FIXTURE-15
        @Test
        @Order(2)
        void secondClassRunsOnItsDataReset(KekropDatabase database) {
            assertThat(DataResetItSupport.count(database, PREFIX_B)).isZero();
            DataResetItSupport.insertAndReadId(database, PREFIX_B, "b");
        }
    }

    @Nested
    @Order(3)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class FirstPrefixAgain {

        @RegisterExtension
        static final KekropDatabaseExtension DATABASE =
                DataResetItSupport.fixture(NAME_A, PREFIX_A);

        // Pins DATABASE-TESTKIT-FIXTURE-14
        // Pins DATABASE-TESTKIT-FIXTURE-15
        // Pins DATABASE-TESTKIT-FINGERPRINT-1
        @Test
        @Order(1)
        void firstKeyUsedAgainRebuildsTheSchemaAndHistoryInFull(KekropDatabase database)
                throws SQLException {
            assertThat(historyOfFirstClass).as("the first class must have run").isNotEmpty();

            assertThat(DataResetItSupport.tables(DATABASE))
                    .as(
                            "the full path: the second prefix's tables are gone, the first prefix's are all there")
                    .contains(PREFIX_A + DataResetItSupport.ENTITY, HISTORY_A)
                    .doesNotContain(PREFIX_B + DataResetItSupport.ENTITY);
            assertThat(DataResetItSupport.columns(DATABASE, PREFIX_A + DataResetItSupport.ENTITY))
                    .containsExactly("id", "code", DataResetItSupport.DROPPABLE_COLUMN);
            assertThat(DataResetItSupport.historyRows(database, HISTORY_A))
                    .as("the history is the baseline of a fresh build, and no entry ran")
                    .hasSameSizeAs(historyOfFirstClass);
            assertThat(DataResetItSupport.count(database, PREFIX_A)).isZero();
            assertThat(ENTRY_RUNS).hasValue(0);
            oidAfterRebuild =
                    DataResetItSupport.oid(DATABASE, PREFIX_A + DataResetItSupport.ENTITY);
        }

        // Pins DATABASE-TESTKIT-FIXTURE-15
        // Pins DATABASE-TESTKIT-DATARESET-2
        @Test
        @Order(2)
        void afterTheRebuildTheRecordIsTrustedAgainAndTheSchemaIsReused() throws SQLException {
            assertThat(oidAfterRebuild).as("the rebuild test must have run").isPositive();

            long oid = DataResetItSupport.oid(DATABASE, PREFIX_A + DataResetItSupport.ENTITY);

            assertThat(oid)
                    .as("the next test of the key runs on a data reset: same table")
                    .isEqualTo(oidAfterRebuild);
            assertThat(ENTRY_RUNS).hasValue(0);
        }
    }
}
