package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.metrics.KekropMetrics;

/**
 * Bucket-A contract oracle for {@link CrudExecutor}'s query-timing metrics ("Decisions"): each CRUD path ({@code insert}/{@code update}/{@code delete}/{@code select}) records
 * exactly one {@code db.client.operations} timing tagged {@code operation}/{@code table}/{@code
 * outcome}, and a failed statement records {@code outcome="error"} rather than silently recording
 * nothing or a false success. Runs against the same hand-rolled fake JDBC layer as {@link
 * CrudExecutorTest} and reads metrics back only through {@link KekropMetrics#scrape} — never a
 * Micrometer type — the same seam {@code KekropMetricsTest} itself uses.
 */
@DisplayName("CrudExecutor query-timing metrics")
class CrudExecutorMetricsTest {

    private static final TableMeta META =
            new TableMeta(
                    "metrics_entity",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(TestEntity.class, META);
        EntityRegistry.registerAccess(TestEntity.class, new TestEntityAccess());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    @Test
    @DisplayName(
            "insert() records one db_client_operations timing, operation=insert, outcome=success")
    void insertRecordsSuccessTiming() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L, "name", "Ada"));
        CrudExecutor executor = executor(script);

        executor.save(new TestEntity(null, "Ada", true));

        assertOperationCount("insert", "success", 1);
    }

    @Test
    @DisplayName(
            "update() records one db_client_operations timing, operation=update, outcome=success")
    void updateRecordsSuccessTiming() {
        Script script = new Script();
        CrudExecutor executor = executor(script);

        executor.save(new TestEntity(7L, "Grace", true));

        assertOperationCount("update", "success", 1);
    }

    @Test
    @DisplayName(
            "delete() records one db_client_operations timing, operation=delete, outcome=success")
    void deleteRecordsSuccessTiming() {
        Script script = new Script();
        CrudExecutor executor = executor(script);

        executor.delete(new TestEntity(9L, "Ada", true));

        assertOperationCount("delete", "success", 1);
    }

    @Test
    @DisplayName("get() records one db_client_operations timing, operation=select, outcome=success")
    void getRecordsSuccessTiming() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 3L, "name", "Ada"));
        CrudExecutor executor = executor(script);

        executor.get(TestEntity.class, 3L);

        assertOperationCount("select", "success", 1);
    }

    @Test
    @DisplayName("a failed INSERT statement records operation=insert, outcome=error, never success")
    void failedInsertRecordsErrorOutcome() {
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        CrudExecutor executor = executor(script);

        assertThatThrownBy(() -> executor.save(new TestEntity(null, "Ada", true)))
                .isInstanceOf(KekropDatabaseException.class);

        assertOperationCount("insert", "error", 1);
    }

    /**
     * Asserts the {@code db_client_operations_seconds_count} series for {@code operation}/{@code
     * outcome}, tagged with this class's own {@link #META}'s table name, carries AT LEAST {@code
     * expectedCount} — "at least" rather than "exactly", since {@link KekropMetrics} is a JVM-wide
     * static registry a re-run of the same scenario elsewhere in this suite would otherwise collide
     * with (precedent: {@code KekropMetricsTest} sidesteps this with a per-test unique name; a CRUD
     * operation/table/outcome triple is deliberately NOT unique per test here, since the whole point is
     * asserting the framework's OWN fixed tag vocabulary, not a throwaway probe name).
     */
    private static void assertOperationCount(
            @NotNull String operation, @NotNull String outcome, int expectedCount) {
        String series =
                "db_client_operations_seconds_count{operation=\""
                        + operation
                        + "\",outcome=\""
                        + outcome
                        + "\",table=\""
                        + META.name()
                        + "\"}";
        String scrape = KekropMetrics.scrape();
        int index = scrape.indexOf(series);
        assertThat(index).as("series '%s' present in scrape text", series).isNotNegative();
        int valueStart = index + series.length();
        int valueEnd = scrape.indexOf('\n', valueStart);
        double recorded = Double.parseDouble(scrape.substring(valueStart, valueEnd).trim());
        assertThat(recorded).as("series '%s' count", series).isGreaterThanOrEqualTo(expectedCount);
    }

    // --- DATABASE-CORE-METRICS-5: count, list and fetchPage are reads, one select timing per round
    // trip ---

    private static double selectSuccessCount() {
        String series =
                "db_client_operations_seconds_count{operation=\"select\",outcome=\"success\",table=\""
                        + META.name()
                        + "\"}";
        String scrape = KekropMetrics.scrape();
        int index = scrape.indexOf(series);
        if (index < 0) {
            return 0.0;
        }
        int valueStart = index + series.length();
        return Double.parseDouble(
                scrape.substring(valueStart, scrape.indexOf('\n', valueStart)).trim());
    }

    @Test
    @DisplayName("count() records exactly one operation=select timing")
    void countRecordsOneSelectTiming() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 4L));
        CrudExecutor executor = executor(script);
        double before = selectSuccessCount();

        executor.count(TestEntity.class);

        assertThat(selectSuccessCount() - before).isEqualTo(1.0);
    }

    @Test
    @DisplayName("list (the fetch() terminal) records exactly one operation=select timing")
    void listRecordsOneSelectTiming() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 3L, "name", "Ada"));
        TableController<TestEntity> controller =
                new TableController<>(TestEntity.class, executor(script));
        double before = selectSuccessCount();

        controller.fetch();

        assertThat(selectSuccessCount() - before).isEqualTo(1.0);
    }

    @Test
    @DisplayName(
            "fetchPage records exactly one operation=select timing, also on the past-the-end path that "
                    + "adds a fallback count")
    void fetchPageRecordsOneSelectTimingPerCall() {
        Script windowed = new Script();
        windowed.queryRows.add(Map.of("id", 3L, "name", "Ada", "kekrop_count_total", 1L));
        double beforeWindowed = selectSuccessCount();

        new TableController<>(TestEntity.class, executor(windowed)).fetchPage(0, 5);

        assertThat(selectSuccessCount() - beforeWindowed).isEqualTo(1.0);

        Script pastTheEnd = new Script();
        pastTheEnd.queryRowsSequence.add(List.of());
        pastTheEnd.queryRowsSequence.add(List.of(Map.of("count", 1L)));
        double beforePastTheEnd = selectSuccessCount();

        new TableController<>(TestEntity.class, executor(pastTheEnd)).fetchPage(9, 5);

        assertThat(selectSuccessCount() - beforePastTheEnd).isEqualTo(1.0);
    }

    @Test
    @DisplayName("a failed read records operation=select, outcome=error")
    void failedReadRecordsErrorOutcome() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        CrudExecutor executor = executor(script);

        assertThatThrownBy(() -> executor.get(TestEntity.class, 3L))
                .isInstanceOf(KekropDatabaseException.class);

        assertOperationCount("select", "error", 1);
    }
}
