package org.kekrop.database.core.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.EntityRegistry;

// Pins DATABASE-CORE-RAW-2, DATABASE-CORE-RAW-3, DATABASE-CORE-RAW-4, DATABASE-CORE-RAW-5,
// DATABASE-CORE-RAW-7,
// DATABASE-CORE-RAW-16, DATABASE-CORE-HOOKS-5.
/**
 * Bucket-A contract oracle for {@link RawExecutor}, pinning the contract: {@code
 * query}/{@code queryAs}/{@code execute} happy paths, {@code null}-parameter binding,
 * the {@code queryAs} full-entity-row requirement, {@code 0} affected rows as a normal
 * {@code execute} outcome, transaction participation via {@code
 * TransactionContext.withConnection}, and {@code SQLException} wrapping that carries the
 * SQL text but never bind values. Runs against the fake JDBC layer in this package — no
 * real JDBC driver — never Mockito.
 */
@DisplayName("RawExecutor contract")
class RawExecutorTest {

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeEntityAccess());
    }

    @BeforeEach
    void resetProbeAccess() {
        probeAccess().refreshSnapshotCalls = 0;
    }

    private static @NotNull ProbeEntityAccess probeAccess() {
        return (ProbeEntityAccess) EntityRegistry.accessOf(ProbeEntity.class);
    }

    private static @NotNull RawExecutor executor(@NotNull Script script) {
        return new RawExecutor(new TransactionContext(FakeConnection.dataSource(script)));
    }

    private static @Nullable Object @NotNull [] paramsOf(@Nullable Object @NotNull ... params) {
        return params;
    }

    // --- query() happy path ----------------------------------------------------------------------

    @Test
    @DisplayName(
            "query() returns every row fully materialized into KekropRow, in order, with bind "
                    + "parameters passed through via setObject")
    void queryReturnsMaterializedRowsInOrder() {
        Script script = new Script();
        script.resultColumns.addAll(List.of("id", "name", "active"));
        script.queryRows.add(Script.row("id", 1L, "name", "Ada", "active", true));
        script.queryRows.add(Script.row("id", 2L, "name", "Grace", "active", false));
        RawExecutor executor = executor(script);

        List<KekropRow> rows =
                executor.query("SELECT * FROM users WHERE active = ?", paramsOf(true));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getLong("id")).isEqualTo(1L);
        assertThat(rows.get(0).getString("name")).isEqualTo("Ada");
        assertThat(rows.get(1).getLong("id")).isEqualTo(2L);
        assertThat(rows.get(1).getBoolean("active")).isFalse();
        assertThat(script.executedSql).containsExactly("SELECT * FROM users WHERE active = ?");
        assertThat(script.lastBinds()).containsExactly(true);
    }

    @Test
    @DisplayName("query() with no matching rows returns an empty list, not an exception")
    void queryWithNoRowsReturnsEmptyList() {
        Script script = new Script();
        script.resultColumns.add("id");
        RawExecutor executor = executor(script);

        List<KekropRow> rows = executor.query("SELECT id FROM users WHERE id = ?", paramsOf(999L));

        assertThat(rows).isEmpty();
    }

    @Test
    @DisplayName("query() with no bind parameters executes the SQL verbatim, binding nothing")
    void queryWithNoParamsBindsNothing() {
        Script script = new Script();
        script.resultColumns.add("count");
        script.queryRows.add(Script.row("count", 5L));
        RawExecutor executor = executor(script);

        executor.query("SELECT COUNT(*) AS count FROM users", paramsOf());

        assertThat(script.lastBinds()).isEmpty();
    }

    // --- null-parameter binding ------------------------------------------------------

    @Test
    @DisplayName(
            "a null bind parameter is bound as an untyped SQL NULL via setNull(index, Types.NULL), "
                    + "never untyped setObject(index, null)")
    void nullParameterBindsUntypedSqlNull() {
        Script script = new Script();
        script.resultColumns.add("id");
        RawExecutor executor = executor(script);

        executor.query("SELECT * FROM users WHERE email = ?", paramsOf((Object) null));

        assertThat(script.lastBinds()).containsExactly(new NullBind(Types.NULL));
    }

    @Test
    @DisplayName("execute() also binds a null parameter as an untyped SQL NULL")
    void executeAlsoBindsNullParameterUntyped() {
        Script script = new Script();
        RawExecutor executor = executor(script);

        executor.execute("UPDATE users SET email = ? WHERE id = ?", paramsOf(null, 7L));

        assertThat(script.lastBinds()).containsExactly(new NullBind(Types.NULL), 7L);
    }

    // --- execute happy path + 0 affected rows is normal -----------------------------

    @Test
    @DisplayName("execute() returns the number of affected rows and passes bind parameters through")
    void executeReturnsAffectedRows() {
        Script script = new Script();
        script.updateCount = 3;
        RawExecutor executor = executor(script);

        int affected =
                executor.execute("UPDATE users SET active = ? WHERE id > ?", paramsOf(false, 10L));

        assertThat(affected).isEqualTo(3);
        assertThat(script.executedSql).containsExactly("UPDATE users SET active = ? WHERE id > ?");
        assertThat(script.lastBinds()).containsExactly(false, 10L);
    }

    @Test
    @DisplayName(
            "execute() affecting 0 rows is a normal outcome, never a fail-fast — unlike the by-id "
                    + "CrudExecutor UPDATE/DELETE contract")
    void executeAffectingZeroRowsIsNormal() {
        Script script = new Script();
        script.updateCount = 0;
        RawExecutor executor = executor(script);

        int affected =
                executor.execute("UPDATE users SET active = false WHERE id = ?", paramsOf(999L));

        assertThat(affected).isZero();
    }

    // --- queryAs happy path + full-entity-row requirement ---------------------------

    @Test
    @DisplayName("queryAs() materializes every row into an entity via EntityAccess.fromRow")
    void queryAsMaterializesEntities() {
        Script script = new Script();
        script.queryRows.add(Script.row("id", 1L, "name", "Ada", "active", true));
        script.queryRows.add(Script.row("id", 2L, "name", "Grace", "active", false));
        RawExecutor executor = executor(script);

        List<ProbeEntity> entities =
                executor.queryAs(ProbeEntity.class, "SELECT * FROM probe", paramsOf());

        assertThat(entities).hasSize(2);
        assertThat(entities.get(0).id()).isEqualTo(1L);
        assertThat(entities.get(0).name()).isEqualTo("Ada");
        assertThat(entities.get(1).id()).isEqualTo(2L);
        assertThat(entities.get(1).active()).isFalse();
    }

    @Test
    @DisplayName(
            "queryAs() refreshes each materialized entity's snapshot exactly once — the "
                    + "same read-side refresh CrudExecutor.get()/list() perform, so an entity read through the raw "
                    + "lane comes back with a snapshot a subsequent save() can rely on")
    void queryAsRefreshesSnapshotOfEachMaterializedEntity() {
        Script script = new Script();
        script.queryRows.add(Script.row("id", 1L, "name", "Ada", "active", true));
        script.queryRows.add(Script.row("id", 2L, "name", "Grace", "active", false));
        RawExecutor executor = executor(script);

        executor.queryAs(ProbeEntity.class, "SELECT * FROM probe", paramsOf());

        assertThat(probeAccess().refreshSnapshotCalls).isEqualTo(2);
    }

    @Test
    @DisplayName("queryAs() with no matching rows returns an empty list")
    void queryAsWithNoRowsReturnsEmptyList() {
        Script script = new Script();
        RawExecutor executor = executor(script);

        List<ProbeEntity> entities =
                executor.queryAs(
                        ProbeEntity.class, "SELECT * FROM probe WHERE id = ?", paramsOf(999L));

        assertThat(entities).isEmpty();
    }

    @Test
    @DisplayName(
            "queryAs() on a result set missing a required entity column fails fast, addressed by "
                    + "entity class, with the 'queryAs requires the full entity row' hint")
    void queryAsOnPartialRowFailsFastWithFullRowHint() {
        Script script = new Script();
        // "active" is missing from this row's columns entirely — ProbeEntityAccess.fromRow asks for
        // it
        // by name and the fake ResultSet throws, mirroring a real driver's "column not found".
        script.queryRows.add(Script.row("id", 1L, "name", "Ada"));
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.queryAs(
                                ProbeEntity.class, "SELECT id, name FROM probe", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("queryAs requires the full entity row")
                .hasCauseInstanceOf(SQLException.class);
    }

    // --- absent-column failure through the KekropRow path (companion to KekropRowTest)
    // -------------

    @Test
    @DisplayName(
            "a column absent from a query() result row fails fast when later read from the "
                    + "returned KekropRow, naming the requested column")
    void queryResultRowFailsFastOnAbsentColumnRead() {
        Script script = new Script();
        script.resultColumns.addAll(List.of("id", "name"));
        script.queryRows.add(Script.row("id", 1L, "name", "Ada"));
        RawExecutor executor = executor(script);

        KekropRow row = executor.query("SELECT id, name FROM probe", paramsOf()).getFirst();

        assertThatThrownBy(() -> row.getBoolean("active"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active");
    }

    @Test
    @DisplayName(
            "query() reads result values by index, not by label — a result set with a duplicate "
                    + "column label (e.g. a joined SELECT * where both sides carry a same-named column) fails "
                    + "fast at KekropRow construction instead of silently collapsing the duplicate")
    void queryResultRowWithDuplicateLabelFailsFast() {
        Script script = new Script();
        script.resultColumns.addAll(List.of("id", "id"));
        script.queryRows.add(Script.row("id", 1L));
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.query(
                                "SELECT o.id, u.id FROM orders o JOIN users u ON "
                                        + "u.id = o.user_id",
                                paramsOf()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id");
    }

    // --- resource hygiene: ResultSet/PreparedStatement closed before the connection is released
    // -----

    @Test
    @DisplayName(
            "query() closes the ResultSet, then the PreparedStatement, before the connection is "
                    + "released back to the pool")
    void queryClosesResultSetThenStatementBeforeConnectionRelease() {
        Script script = new Script();
        script.resultColumns.add("id");
        script.queryRows.add(Script.row("id", 1L));
        RawExecutor executor = executor(script);

        executor.query("SELECT id FROM users", paramsOf());

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    @Test
    @DisplayName(
            "execute() closes the PreparedStatement before the connection is released back to the "
                    + "pool")
    void executeClosesStatementBeforeConnectionRelease() {
        Script script = new Script();
        RawExecutor executor = executor(script);

        executor.execute("UPDATE users SET active = true WHERE id = ?", paramsOf(1L));

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close");
    }

    // --- transaction participation -----------------------------------------------------

    @Test
    @DisplayName(
            "a raw operation issued inside db.transaction(...) rides the bound connection — no new "
                    + "machinery, TransactionContext.withConnection is the single execution point")
    void rawOperationInsideTransactionRidesTheBoundConnection() {
        Script script = new Script();
        script.resultColumns.add("count");
        script.queryRows.add(Script.row("count", 1L));
        TransactionContext context = new TransactionContext(FakeConnection.dataSource(script));
        RawExecutor executor = new RawExecutor(context);

        context.transaction(() -> {
            executor.execute("UPDATE probe SET active = true WHERE id = ?", paramsOf(1L));
            executor.query("SELECT COUNT(*) AS count FROM probe", paramsOf());
            return null;
        });

        // Exactly one physical connection was ever issued for the whole transaction — proof both
        // raw
        // calls rode the same bound connection instead of each borrowing its own.
        assertThat(script.connectionsIssued).isEqualTo(1);
        assertThat(script.executedSql).hasSize(2);
        // Only ONE "connection.open" ever appears (asserted above via connectionsIssued == 1); the
        // trailing "connection.close" is TransactionContext's own end-of-transaction cleanup after
        // commit.
        assertThat(script.events).contains("connection.commit");
    }

    @Test
    @DisplayName(
            "the same two raw operations issued outside any transaction each borrow their own "
                    + "physical connection")
    void rawOperationsOutsideTransactionEachBorrowOwnConnection() {
        Script script = new Script();
        RawExecutor executor = executor(script);

        executor.execute("UPDATE probe SET active = true WHERE id = ?", paramsOf(1L));
        executor.execute("UPDATE probe SET active = false WHERE id = ?", paramsOf(2L));

        assertThat(script.connectionsIssued).isEqualTo(2);
    }

    // --- SQLException wrapping: SQL text carried, bind values never leaked -------------

    @Test
    @DisplayName(
            "query() wraps a genuine JDBC executeQuery() failure, the message carries the SQL text "
                    + "but never the bind values")
    void queryWrapsJdbcFailureWithSqlTextNeverBindValues() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.query(
                                "SELECT * FROM secrets WHERE token = ?", paramsOf("s3cr3t-token")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class)
                .hasMessageContaining("SELECT * FROM secrets WHERE token = ?")
                .hasMessageNotContaining("s3cr3t-token");
    }

    @Test
    @DisplayName(
            "execute() wraps a genuine JDBC executeUpdate() failure, the message carries the SQL "
                    + "text but never the bind values")
    void executeWrapsJdbcFailureWithSqlTextNeverBindValues() {
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.execute(
                                "UPDATE secrets SET token = ? WHERE id = ?",
                                paramsOf("s3cr3t-token", 1L)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class)
                .hasMessageContaining("UPDATE secrets SET token = ? WHERE id = ?")
                .hasMessageNotContaining("s3cr3t-token");
    }

    @Test
    @DisplayName("queryAs() wraps a genuine JDBC executeQuery() failure the same way")
    void queryAsWrapsJdbcQueryFailure() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        RawExecutor executor = executor(script);

        assertThatThrownBy(() ->
                        executor.queryAs(ProbeEntity.class, "SELECT * FROM probe", paramsOf()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class)
                .hasMessageContaining("SELECT * FROM probe");
    }
}
