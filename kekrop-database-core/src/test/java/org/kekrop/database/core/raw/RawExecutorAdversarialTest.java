package org.kekrop.database.core.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;

// Pins DATABASE-CORE-RAW-3, DATABASE-CORE-RAW-5, DATABASE-CORE-RAW-7.
/**
 * Adversarial edge-case coverage for {@link RawExecutor}, companion to the Bucket-A
 * oracle {@link RawExecutorTest}: null-argument fail-fasts on every public method, an empty-SQL
 * boundary input, {@code queryAs} atomicity when a materialization failure hits a row AFTER the
 * first one already succeeded, resource hygiene when a genuine JDBC-level failure strikes before any
 * {@link ResultSet} was even opened, transaction rollback when a raw operation fails inside {@code
 * db.transaction(...)} (the {@link RawExecutorTest} companion only covers the commit path), and {@code
 * queryAs}'s tolerance of extra, unrelated columns beyond the entity's own. Runs against the same
 * fake JDBC layer as {@link RawExecutorTest} — no real JDBC driver, never Mockito.
 *
 * <p>Uses its own {@link AdversarialProbeEntity}/{@link AdversarialProbeAccess} pair, distinct from
 * {@link RawExecutorTest}'s {@link ProbeEntity}/{@link ProbeEntityAccess}, to avoid a
 * duplicate-registration clash against the shared, process-wide {@link EntityRegistry}.
 */
@DisplayName("RawExecutor adversarial edge cases")
class RawExecutorAdversarialTest {

    private static final class AdversarialProbeEntity implements KekropEntity {
        private final @Nullable Long id;

        AdversarialProbeEntity(@Nullable Long id) {
            this.id = id;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class AdversarialProbeAccess
            implements EntityAccess<AdversarialProbeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull AdversarialProbeEntity entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException(
                    "attributeValue() is never exercised by this suite");
        }

        @Override
        public void writeId(@NotNull AdversarialProbeEntity entity, long id) {
            throw new UnsupportedOperationException("writeId() is never exercised by this suite");
        }

        @Override
        public @NotNull AdversarialProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            Long id = (Long) row.getObject("id");
            // Read "name"/"active" too, mirroring a real generated fromRow that needs every entity
            // column — a missing one must still surface as an SQLException here.
            row.getObject("name");
            row.getObject("active");
            return new AdversarialProbeEntity(id);
        }

        @Override
        public @Nullable Long versionValue(@NotNull AdversarialProbeEntity entity) {
            throw new UnsupportedOperationException(
                    "versionValue() is never exercised by this suite");
        }

        @Override
        public void writeVersion(@NotNull AdversarialProbeEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "writeVersion() is never exercised by this suite");
        }
    }

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.registerAccess(AdversarialProbeEntity.class, new AdversarialProbeAccess());
    }

    private static @NotNull RawExecutor executor(@NotNull Script script) {
        return new RawExecutor(new TransactionContext(FakeConnection.dataSource(script)));
    }

    private static @Nullable Object @NotNull [] paramsOf(@Nullable Object @NotNull ... params) {
        return params;
    }

    // --- null-argument fail-fast: an NPE, never a wrapped KekropDatabaseException
    // -------------------

    @Test
    @DisplayName("query() rejects a null sql")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void queryRejectsNullSql() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.query(null, paramsOf()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("query() rejects a null params array")
    @SuppressWarnings("DataFlowIssue")
    void queryRejectsNullParamsArray() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.query("SELECT 1", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("execute() rejects a null sql")
    @SuppressWarnings("DataFlowIssue")
    void executeRejectsNullSql() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.execute(null, paramsOf()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("execute() rejects a null params array")
    @SuppressWarnings("DataFlowIssue")
    void executeRejectsNullParamsArray() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.execute("UPDATE probe SET x = 1", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("queryAs() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue")
    void queryAsRejectsNullEntityClass() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.queryAs(null, "SELECT 1", paramsOf()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("queryAs() rejects a null sql")
    @SuppressWarnings("DataFlowIssue")
    void queryAsRejectsNullSql() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.queryAs(AdversarialProbeEntity.class, null, paramsOf()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("queryAs() rejects a null params array")
    @SuppressWarnings("DataFlowIssue")
    void queryAsRejectsNullParamsArray() {
        RawExecutor executor = executor(new Script());

        assertThatThrownBy(() -> executor.queryAs(AdversarialProbeEntity.class, "SELECT 1", null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- boundary/degenerate SQL text ------------------------------------------------------------

    @Test
    @DisplayName(
            "an empty SQL string is passed through verbatim — the raw lane never validates SQL "
                    + "content, only routes it to the driver")
    void emptySqlIsPassedThroughVerbatim() {
        Script script = new Script();
        RawExecutor executor = executor(script);

        executor.execute("", paramsOf());

        assertThat(script.executedSql).containsExactly("");
    }

    // --- queryAs() atomicity: a mid-iteration materialization failure discards no partial result
    // ------

    @Test
    @DisplayName(
            "queryAs() failing to materialize a row AFTER the first row already succeeded discards "
                    + "the whole call — no partial list ever escapes — and every JDBC resource is still closed")
    void queryAsFailingOnSecondRowIsAtomicAndCleansUpResources() {
        Script script = new Script();
        script.queryRows.add(Script.row("id", 1L, "name", "Ada", "active", true));
        script.queryRows.add(Script.row("id", 2L, "name", "Grace")); // "active" missing on row 2

        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.queryAs(
                                AdversarialProbeEntity.class, "SELECT * FROM probe", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(AdversarialProbeEntity.class.getName())
                .hasMessageContaining("queryAs requires the full entity row");
        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    // --- resource hygiene on a genuine JDBC-level failure that strikes before a ResultSet ever
    // opens ---

    @Test
    @DisplayName(
            "query() still closes the PreparedStatement and releases the connection when "
                    + "executeQuery() itself throws before any ResultSet exists")
    void queryClosesStatementAndReleasesConnectionOnExecuteQueryFailure() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() -> executor.query("SELECT * FROM probe", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close");
        assertThat(script.events).doesNotContain("resultSet.close");
    }

    @Test
    @DisplayName(
            "execute() still closes the PreparedStatement and releases the connection when "
                    + "executeUpdate() itself throws")
    void executeClosesStatementAndReleasesConnectionOnExecuteUpdateFailure() {
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() -> executor.execute("UPDATE probe SET x = 1", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close");
    }

    @Test
    @DisplayName(
            "queryAs() still closes the PreparedStatement and releases the connection when "
                    + "executeQuery() itself throws before any ResultSet exists")
    void queryAsClosesStatementAndReleasesConnectionOnExecuteQueryFailure() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.queryAs(
                                AdversarialProbeEntity.class, "SELECT * FROM probe", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close");
        assertThat(script.events).doesNotContain("resultSet.close");
    }

    // --- transaction rollback on failure (companion: the happy/commit path lives in --------
    // --- RawExecutorTest.rawOperationInsideTransactionRidesTheBoundConnection)
    // --------------------------

    @Test
    @DisplayName(
            "a raw operation's failure inside db.transaction(...) rolls back the bound connection "
                    + "instead of committing it, riding the same single connection throughout")
    void rawOperationFailureInsideTransactionRollsBack() {
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        TransactionContext context = new TransactionContext(FakeConnection.dataSource(script));
        RawExecutor executor = new RawExecutor(context);

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            executor.execute(
                                    "UPDATE probe SET active = true WHERE id = ?", paramsOf(1L));
                            return null;
                        }))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(script.connectionsIssued).isEqualTo(1);
        assertThat(script.events).contains("connection.rollback");
        assertThat(script.events).doesNotContain("connection.commit");
    }

    // --- queryAs() tolerates extra, unused columns beyond the entity's own (over-selection)
    // -----------

    @Test
    @DisplayName(
            "queryAs() tolerates a result set carrying extra columns beyond the entity's own — only "
                    + "a MISSING column is rejected, an over-selected SELECT * with unrelated joined columns is "
                    + "fine")
    void queryAsToleratesExtraColumnsBeyondTheEntity() {
        Script script = new Script();
        script.queryRows.add(
                Script.row(
                        "id", 1L, "name", "Ada", "active", true, "extra_joined_column", "noise"));
        RawExecutor executor = executor(script);

        List<AdversarialProbeEntity> entities =
                executor.queryAs(
                        AdversarialProbeEntity.class, "SELECT * FROM probe JOIN other", paramsOf());

        assertThat(entities).hasSize(1);
        assertThat(entities.getFirst().id()).isEqualTo(1L);
    }

    // --- constructor null-safety --------------------------------------
    // Every method-level null-argument fail-fast above is pinned, but the entry point that builds a
    // RawExecutor in the first place — its own constructor's Objects.requireNonNull guard — had no
    // test anywhere in the suite.

    @Test
    @DisplayName("constructor rejects a null transactionContext")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullTransactionContext() {
        assertThatThrownBy(() -> new RawExecutor(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("transactionContext");
    }

    private static final class UnregisteredProbeEntity
            implements org.kekrop.database.KekropEntity {}

    @Test
    @DisplayName(
            "queryAs() on an entity class the build never processed fails through EntityRegistry.accessOf "
                    + "with an addressed KekropDatabaseException, before any statement is prepared")
    void queryAsOnAnUnregisteredEntityClassFailsThroughTheRegistry() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        executor(script)
                                .queryAs(UnregisteredProbeEntity.class, "SELECT 1", paramsOf()))
                .isInstanceOf(org.kekrop.database.KekropDatabaseException.class)
                .hasMessageContaining(UnregisteredProbeEntity.class.getName());
        assertThat(script.executedSql).isEmpty();
    }
}
