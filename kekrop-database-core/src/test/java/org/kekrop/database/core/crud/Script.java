package org.kekrop.database.core.crud;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Mutable configuration + capture object shared by {@link FakeConnection}/{@link FakePreparedStatement}
 * for one {@link CrudExecutor} call under test: what the fake JDBC layer should return, and what SQL
 * text/binds it actually saw — a hand-rolled, dependency-free double (precedent: {@code
 * org.kekrop.database.core.connection.FakeConnection}), never a real JDBC driver or Mockito (a
 * {@link java.sql.PreparedStatement}/{@link java.sql.ResultSet} boundary this simple is cheaper and
 * more transparent as a real fake than a mock).
 */
final class Script {

    /** {@code executeUpdate()}'s return value. */
    int updateCount = 1;

    /** Rows {@code executeQuery()} returns, each a column-name → value map, in row order. */
    final List<Map<String, Object>> queryRows = new ArrayList<>();

    /**
     * Optional per-call row batches, dispensed one per {@code executeQuery} call, in order
     * — for a test whose ONE {@link CrudExecutor} call issues MORE THAN ONE {@code executeQuery}
     * and needs each to see a DIFFERENT row set (e.g. {@code CrudExecutor.fetchPage}'s past-the-end
     * fallback: the windowed {@code SELECT} returns zero rows, then a separate {@code COUNT(*)} query
     * returns the total). Empty by default — every existing test keeps reading from the single shared
     * {@link #queryRows} list instead, unaffected; when non-empty, {@code executeQuery} polls the next
     * batch here first and falls back to {@link #queryRows} only once this queue is exhausted.
     */
    final Deque<List<Map<String, Object>>> queryRowsSequence = new ArrayDeque<>();

    /** Rows {@code getGeneratedKeys()} returns, same shape as {@link #queryRows}. */
    final List<Map<String, Object>> generatedKeyRows = new ArrayList<>();

    /** Every SQL text executed, in call order — one entry per {@code executeUpdate()}/{@code executeQuery()}. */
    final List<String> executedSql = new ArrayList<>();

    /**
     * Bind values per executed statement, in call order — one entry per {@code executeUpdate()}/{@code
     * executeQuery()}, each positional (index 0 = placeholder 1).
     */
    final List<List<Object>> executedBinds = new ArrayList<>();

    /**
     * Adversarial-coverage additions: a single ordered lifecycle log across every fake JDBC
     * object sharing this {@link Script} — {@code "connection.open"}/{@code "connection.close"}/{@code
     * "connection.commit"}/{@code "connection.rollback"}/{@code "preparedStatement.close"}/{@code
     * "resultSet.close"} — so a test can assert resource hygiene (every opened statement/result set
     * closes, on both the success and the failure path) and transaction-scoped connection reuse (exactly
     * one {@code "connection.open"} across several {@link CrudExecutor} calls inside one bound
     * transaction) without a dedicated tracking field per concern.
     */
    final List<String> events = new ArrayList<>();

    /** The number of {@code DataSource.getConnection()} calls served against this script so far. */
    int connectionsIssued = 0;

    /**
     * Every {@code Connection.createArrayOf(typeName, elements)} call {@link FakeConnection} served, in
     * call order — the array-bind counterpart of {@link #executedBinds}: a test asserts against
     * this list instead of unwrapping the opaque {@link java.sql.Array} double {@code createArrayOf}
     * itself returns.
     */
    final List<ArrayCreation> arrayCreations = new ArrayList<>();

    /**
     * When non-{@code null}, the next {@code PreparedStatement.executeUpdate()} throws this instead of
     * returning {@link #updateCount} — simulates a JDBC-level failure (as opposed to the framework's own
     * fail-fast exceptions) to exercise resource closing on that path.
     */
    @Nullable SQLException failOnExecuteUpdate;

    /** Same as {@link #failOnExecuteUpdate}, for {@code PreparedStatement.executeQuery()}. */
    @Nullable SQLException failOnExecuteQuery;

    /**
     * The {@code java.sql.Types} code of every three-argument {@code setObject(index, value, sqlType)} call,
     * in call order across the whole script (DATABASE-CORE-CRUD-10: a non-null value binds with its logical
     * SQL type). The bound values themselves stay in {@link #executedBinds}.
     */
    final List<Integer> setObjectSqlTypes = new ArrayList<>();

    /**
     * The generated-key column names of every {@code prepareStatement(sql, String[] columnNames)} call, in
     * call order (DATABASE-CORE-CRUD-2: INSERT asks for the {@code id} column by name).
     */
    final List<List<String>> generatedKeyColumns = new ArrayList<>();

    /** The bind values of the most recently executed statement. */
    @NotNull
    List<Object> lastBinds() {
        return executedBinds.getLast();
    }
}
