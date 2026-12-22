package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The joinable transaction against a live PostgreSQL: a nested {@code transaction(...)} or
 * {@code joinableTransaction(...)} inside a {@code joinableTransaction(...)} joins it flat, an exception from the joined call dooms the outer
 * transaction, and every other nesting still fails fast.
 *
 * <p>Visibility from outside is judged on a separate raw JDBC connection, so "not before the outer
 * commit" is a real isolation check and not the same connection reading its own writes. The tables
 * carry no {@code kekrop_} prefix, so schema reconciliation never treats them as orphans.
 */
// Pins DATABASE-CORE-TRANSACTION-6
// Pins DATABASE-CORE-TRANSACTION-10
// Pins DATABASE-CORE-TRANSACTION-12
// Pins DATABASE-CORE-TRANSACTION-13
// Pins DATABASE-CORE-TRANSACTION-14
// Pins DATABASE-CORE-TRANSACTION-15
// Pins DATABASE-CORE-TRANSACTION-16
class JoinableTransactionIT {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable(ItDatabaseSettings.ENV_JDBC_URL)
                    .userVariable(ItDatabaseSettings.ENV_USER)
                    .passwordVariable(ItDatabaseSettings.ENV_PASSWORD)
                    .databaseName("kekrop-it-joinable")
                    .build();

    @BeforeEach
    void createTables(KekropDatabase database) {
        database.execute("CREATE TABLE jt_rows (id int)");
        database.execute("CREATE TABLE jt_other (id int)");
    }

    @Test
    @DisplayName(
            "a nested transaction joins the joinable one: both writes appear only after the outer commit")
    void nestedTransactionJoinsAndBothWritesAreVisibleOnlyAfterTheOuterCommit(
            KekropDatabase database) throws SQLException {
        AtomicReference<Long> outsideBeforeCommit = new AtomicReference<>();

        database.joinableTransaction(() -> {
            database.transaction(() -> database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1));
            database.execute("INSERT INTO jt_rows (id) VALUES (?)", 2);
            outsideBeforeCommit.set(countFromAnotherConnection("jt_rows"));
        });

        assertThat(outsideBeforeCommit.get())
                .as("another connection sees neither write while the outer transaction is open")
                .isZero();
        assertThat(countFromAnotherConnection("jt_rows"))
                .as("both writes are visible after the outer commit")
                .isEqualTo(2L);
    }

    @Test
    @DisplayName("a nested transaction does not commit on its own completion")
    void nestedCompletionCommitsNothing(KekropDatabase database) {
        AtomicReference<Long> outsideAfterNestedCompleted = new AtomicReference<>();

        database.joinableTransaction(() -> {
            database.transaction(() -> database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1));
            outsideAfterNestedCompleted.set(countFromAnotherConnection("jt_rows"));
        });

        assertThat(outsideAfterNestedCompleted.get()).isZero();
    }

    @Test
    @DisplayName(
            "a joined transaction returns its callback's result and the joinable one returns its own")
    void resultsAreReturnedFromBothLevels(KekropDatabase database) {
        String outer =
                database.joinableTransaction(() -> {
                    String inner = database.transaction(() -> "inner");
                    return "outer+" + inner;
                });

        assertThat(outer).isEqualTo("outer+inner");
    }

    @Test
    @DisplayName(
            "an exception thrown by the outer joinable transaction rolls back and is rethrown unchanged")
    void outerFailureRollsBackAndRethrowsTheSameInstance(KekropDatabase database)
            throws SQLException {
        IllegalStateException failure = new IllegalStateException("outer failed");

        assertThatThrownBy(() ->
                        database.joinableTransaction(() -> {
                            database.transaction(() ->
                                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1));
                            throw failure;
                        }))
                .isSameAs(failure);

        assertThat(countFromAnotherConnection("jt_rows")).isZero();
    }

    @Test
    @DisplayName(
            "an exception from the joined transaction, caught and swallowed, still rolls back both writes "
                    + "and the outer completion throws KekropDatabaseException")
    void swallowedJoinedFailureRollsBackEverythingAndTheOuterCompletionThrows(
            KekropDatabase database) throws SQLException {
        IllegalStateException failure = new IllegalStateException("joined failed");
        AtomicReference<Throwable> seenByCaller = new AtomicReference<>();

        assertThatThrownBy(() ->
                        database.joinableTransaction(() -> {
                            database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                            try {
                                database.transaction(() -> {
                                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 2);
                                    throw failure;
                                });
                            } catch (IllegalStateException swallowed) {
                                seenByCaller.set(swallowed);
                            }
                            return "looked fine to the caller";
                        }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("joined");

        assertThat(seenByCaller.get())
                .as("the joined call rethrows the exception to its caller unchanged")
                .isSameAs(failure);
        assertThat(countFromAnotherConnection("jt_rows"))
                .as("neither the outer nor the joined write is committed")
                .isZero();
    }

    @Test
    @DisplayName("a swallowed joined failure also dooms the Runnable overload")
    void swallowedJoinedFailureAlsoDoomsTheRunnableOverload(KekropDatabase database)
            throws SQLException {
        Runnable work =
                () -> {
                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                    try {
                        database.transaction(() -> {
                            throw new IllegalStateException("joined failed");
                        });
                    } catch (IllegalStateException ignored) {
                        // swallowed on purpose: the outer transaction must still not commit
                    }
                };

        assertThatThrownBy(() -> database.joinableTransaction(work))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(countFromAnotherConnection("jt_rows")).isZero();
    }

    @Test
    @DisplayName("a nested ordinary transaction outside a joinable one still fails fast")
    void nestedOrdinaryTransactionStillFailsFast(KekropDatabase database) throws SQLException {
        assertThatThrownBy(() -> database.transaction(() -> database.transaction(() -> "nested")))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(countFromAnotherConnection("jt_rows")).isZero();
    }

    @Test
    @DisplayName("a joinable transaction opened inside an ordinary transaction fails fast")
    void joinableTransactionInsideAnOrdinaryOneFailsFast(KekropDatabase database)
            throws SQLException {
        assertThatThrownBy(() ->
                        database.transaction(() -> {
                            database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                            return database.joinableTransaction(() -> "nested");
                        }))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(countFromAnotherConnection("jt_rows"))
                .as("the refused call fails the ordinary transaction, which rolls back")
                .isZero();
    }

    @Test
    @DisplayName(
            "a joinable transaction opened inside another joinable one joins it: the write is invisible "
                    + "before the outer commit and an outer rollback drops it")
    void joinableTransactionInsideAJoinableOneJoinsIt(KekropDatabase database) throws SQLException {
        AtomicReference<Long> outsideAfterNestedCompleted = new AtomicReference<>();
        IllegalStateException failure = new IllegalStateException("outer failed");

        assertThatThrownBy(() ->
                        database.joinableTransaction(() -> {
                            database.joinableTransaction(() ->
                                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1));
                            outsideAfterNestedCompleted.set(countFromAnotherConnection("jt_rows"));
                            throw failure;
                        }))
                .isSameAs(failure);

        assertThat(outsideAfterNestedCompleted.get())
                .as("the joined call committed nothing on its own")
                .isZero();
        assertThat(countFromAnotherConnection("jt_rows"))
                .as("the outer rollback dropped the joined write")
                .isZero();
    }

    @Test
    @DisplayName(
            "a nested joinableTransaction joins at any depth, returns its result and commits with the outer")
    void nestedJoinableTransactionsCommitTogetherAtAnyDepth(KekropDatabase database)
            throws SQLException {
        String result =
                database.joinableTransaction(() -> {
                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                    return database.joinableTransaction(() -> {
                        database.execute("INSERT INTO jt_rows (id) VALUES (?)", 2);
                        database.joinableTransaction(
                                () -> database.execute("INSERT INTO jt_rows (id) VALUES (?)", 3));
                        return "deep";
                    });
                });

        assertThat(result).isEqualTo("deep");
        assertThat(countFromAnotherConnection("jt_rows")).isEqualTo(3L);
    }

    @Test
    @DisplayName(
            "an exception from a joined joinableTransaction, swallowed by the caller, still rolls everything "
                    + "back and the outer completion throws KekropDatabaseException")
    void swallowedFailureOfAJoinedJoinableTransactionRollsBackEverything(KekropDatabase database)
            throws SQLException {
        IllegalStateException failure = new IllegalStateException("joined failed");
        AtomicReference<Throwable> seenByCaller = new AtomicReference<>();

        assertThatThrownBy(() ->
                        database.joinableTransaction(() -> {
                            database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                            try {
                                database.joinableTransaction(() -> {
                                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 2);
                                    throw failure;
                                });
                            } catch (IllegalStateException swallowed) {
                                seenByCaller.set(swallowed);
                            }
                            return "looked fine to the caller";
                        }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("joined");

        assertThat(seenByCaller.get()).isSameAs(failure);
        assertThat(countFromAnotherConnection("jt_rows")).isZero();
    }

    @Test
    @DisplayName("a swallowed joined joinableTransaction failure also dooms the Runnable overload")
    void swallowedJoinedJoinableFailureAlsoDoomsTheRunnableOverload(KekropDatabase database)
            throws SQLException {
        Runnable work =
                () -> {
                    database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                    try {
                        database.joinableTransaction(() -> {
                            throw new IllegalStateException("joined failed");
                        });
                    } catch (IllegalStateException ignored) {
                        // swallowed on purpose: the outer transaction must still not commit
                    }
                };

        assertThatThrownBy(() -> database.joinableTransaction(work))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(countFromAnotherConnection("jt_rows")).isZero();
    }

    @Test
    @DisplayName(
            "isTransactionBound is false outside, true inside an ordinary and inside a joinable transaction, "
                    + "and false again afterwards")
    void isTransactionBoundReflectsTheThreadsTransaction(KekropDatabase database) {
        boolean outside = database.isTransactionBound();
        AtomicReference<Boolean> insideOrdinary = new AtomicReference<>();
        AtomicReference<Boolean> insideJoinable = new AtomicReference<>();
        AtomicReference<Boolean> insideJoined = new AtomicReference<>();

        database.transaction(() -> insideOrdinary.set(database.isTransactionBound()));
        database.joinableTransaction(() -> {
            insideJoinable.set(database.isTransactionBound());
            database.transaction(() -> insideJoined.set(database.isTransactionBound()));
        });

        assertThat(outside).isFalse();
        assertThat(insideOrdinary.get()).isTrue();
        assertThat(insideJoinable.get()).isTrue();
        assertThat(insideJoined.get()).isTrue();
        assertThat(database.isTransactionBound()).isFalse();
    }

    @Test
    @DisplayName(
            "isTransactionBound is false for another KekropDatabase while only this one has a transaction")
    void isTransactionBoundIsFalseForAnotherDatabase(KekropDatabase database) {
        try (KekropDatabase other = openOtherDatabase()) {
            AtomicReference<Boolean> otherInside = new AtomicReference<>();
            AtomicReference<Boolean> thisInside = new AtomicReference<>();

            database.joinableTransaction(() -> {
                thisInside.set(database.isTransactionBound());
                otherInside.set(other.isTransactionBound());
            });

            assertThat(thisInside.get()).isTrue();
            assertThat(otherInside.get()).isFalse();
        }
    }

    @Test
    @DisplayName("isTransactionBound only reads: calling it never opens or alters a transaction")
    void isTransactionBoundNeverOpensATransaction(KekropDatabase database) throws SQLException {
        database.isTransactionBound();
        database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);

        assertThat(database.isTransactionBound()).isFalse();
        assertThat(countFromAnotherConnection("jt_rows"))
                .as("the insert ran in auto-commit mode, so the query left no transaction open")
                .isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a call on another KekropDatabase is not joined and commits independently of the outer one")
    void anotherDatabaseIsNotJoined(KekropDatabase database) throws SQLException {
        try (KekropDatabase other = openOtherDatabase()) {
            IllegalStateException failure = new IllegalStateException("outer failed");

            assertThatThrownBy(() ->
                            database.joinableTransaction(() -> {
                                database.execute("INSERT INTO jt_rows (id) VALUES (?)", 1);
                                other.transaction(() ->
                                        other.execute("INSERT INTO jt_other (id) VALUES (?)", 1));
                                throw failure;
                            }))
                    .isSameAs(failure);

            assertThat(countFromAnotherConnection("jt_other"))
                    .as(
                            "the other database's own transaction committed regardless of the outer rollback")
                    .isEqualTo(1L);
            assertThat(countFromAnotherConnection("jt_rows"))
                    .as("the joinable database's own write is rolled back")
                    .isZero();
        }
    }

    private static KekropDatabase openOtherDatabase() {
        ConnectionSettings settings = DATABASE.settings();
        KekropDatabaseConfig otherConfig =
                new KekropDatabaseConfig(
                        settings.jdbcUrl(),
                        settings.user(),
                        settings.password(),
                        null,
                        "kekrop-it-joinable-other",
                        KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                        KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                        KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                        SchemaChangesMode.AUTO);
        return KekropDatabase.open(otherConfig);
    }

    private static long countFromAnotherConnection(@NotNull String table) {
        try (Connection connection = DATABASE.settings().openConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rows.next();
            return rows.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException("count from a separate connection failed", e);
        }
    }
}
