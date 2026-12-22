package org.kekrop.database.core.raw;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Mutable configuration + capture object shared by {@link FakeConnection}/{@link
 * FakePreparedStatement}/{@link FakeResultSet} for one {@link RawExecutor} call under test — a
 * hand-rolled, dependency-free double (precedent: {@code org.kekrop.database.core.crud.Script}), never a
 * real JDBC driver or Mockito.
 */
final class Script {

    /** {@code executeUpdate()}'s return value. */
    int updateCount = 1;

    /**
     * The column labels {@code ResultSetMetaData} reports, in order — {@link RawExecutor#query} reads
     * these once per call to build every {@link KekropRow} of the result. Independent of {@link
     * #queryRows}' own keys, so a test can exercise metadata/row-content mismatches deliberately.
     */
    final List<String> resultColumns = new ArrayList<>();

    /**
     * Rows {@code executeQuery()} returns, each a column-name → value map (original case preserved), in
     * row order. {@link FakeResultSet#create} throws a {@link SQLException} — mirroring a real driver —
     * when {@code getObject(label)} is asked for a label absent from the current row's map, which is how
     * the {@code queryAs()} "missing column" scenario is exercised.
     */
    final List<Map<String, Object>> queryRows = new ArrayList<>();

    /** Every SQL text executed, in call order — one entry per {@code executeUpdate()}/{@code executeQuery()}. */
    final List<String> executedSql = new ArrayList<>();

    /**
     * Bind values per executed statement, in call order — one entry per {@code executeUpdate()}/{@code
     * executeQuery()}, each positional (index 0 = placeholder 1).
     */
    final List<List<Object>> executedBinds = new ArrayList<>();

    /**
     * A single ordered lifecycle log across every fake JDBC object sharing this {@link Script} — {@code
     * "connection.open"}/{@code "connection.close"}/{@code "preparedStatement.close"}/{@code
     * "resultSet.close"} (precedent: {@code crud.Script}) — so a test can assert resource hygiene and
     * transaction-scoped connection reuse.
     */
    final List<String> events = new ArrayList<>();

    /** The number of {@code DataSource.getConnection()} calls served against this script so far. */
    int connectionsIssued = 0;

    /**
     * When non-{@code null}, the next {@code PreparedStatement.executeUpdate()} throws this instead of
     * returning {@link #updateCount} — simulates a genuine JDBC-level failure.
     */
    @Nullable SQLException failOnExecuteUpdate;

    /** Same as {@link #failOnExecuteUpdate}, for {@code PreparedStatement.executeQuery()}. */
    @Nullable SQLException failOnExecuteQuery;

    /** The bind values of the most recently executed statement. */
    @NotNull
    List<Object> lastBinds() {
        return executedBinds.getLast();
    }

    /** Convenience: appends one row built from {@code entries} (column, value, column, value, ...). */
    static @NotNull Map<String, Object> row(@Nullable Object @NotNull ... entries) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            row.put((String) entries[i], entries[i + 1]);
        }
        return row;
    }
}
