package org.kekrop.database.core.raw;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;

/**
 * The public raw lane's internal machinery ({@code DATABASE-CORE-RAW-1}):
 * backs {@link org.kekrop.database.core.KekropDatabase#query}, {@link
 * org.kekrop.database.core.KekropDatabase#queryAs} and {@link
 * org.kekrop.database.core.KekropDatabase#execute}. Every statement is bind-parameter only — never
 * value interpolation — and every operation routes through {@link
 * TransactionContext#withConnection}, the same single execution point {@code
 * CrudExecutor} uses, so a raw operation issued inside {@code db.transaction(...)} rides the bound
 * connection automatically.
 *
 * <p><b>One instance per open {@code KekropDatabase}</b>, constructed once at {@code
 * open(...)} time from that instance's {@link TransactionContext}; stateless beyond that reference and
 * safe for concurrent use. No {@link
 * org.kekrop.database.core.dialect.Dialect} dependency: the raw lane runs whatever SQL the caller
 * wrote, verbatim.
 *
 * <p><b>{@code SQLException} wrapping.</b> Any {@link SQLException} raised while
 * preparing/binding/executing a statement is wrapped in an addressed {@link KekropDatabaseException}
 * whose message carries the SQL text — never the bind values, which may be sensitive — with the
 * original {@link SQLException} retained as the cause.
 */
public final class RawExecutor {

    private final @NotNull TransactionContext transactionContext;

    /**
     * Creates the raw lane over {@code transactionContext}.
     *
     * @param transactionContext the transaction primitive every operation routes through
     * @throws NullPointerException if {@code transactionContext} is {@code null}
     */
    public RawExecutor(@NotNull TransactionContext transactionContext) {
        this.transactionContext = Objects.requireNonNull(transactionContext, "transactionContext");
    }

    /**
     * Runs {@code sql} as a query and returns every result row, fully materialized (no
     * streaming — the {@link ResultSet} is entirely consumed before {@link
     * TransactionContext#withConnection} releases the connection).
     *
     * @param sql    the query text, with {@code ?} bind-parameter placeholders
     * @param params the bind values, positional, matching {@code sql}'s placeholders
     * @return every result row, fully materialized
     * @throws KekropDatabaseException wrapping any {@link SQLException}
     * @throws NullPointerException    if {@code sql} or {@code params} is {@code null}
     */
    public @NotNull List<@NotNull KekropRow> query(
            @NotNull String sql, @Nullable Object @NotNull [] params) {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(params, "params");

        return Objects.requireNonNull(
                transactionContext.withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        bindParams(ps, params);
                        try (ResultSet rs = ps.executeQuery()) {
                            return readRows(rs);
                        }
                    } catch (SQLException e) {
                        throw wrapSqlException(e, sql);
                    }
                }),
                "the ConnectionCallback for query() always returns a List, never null");
    }

    /**
     * Runs {@code sql} as a query and materializes every result row into an {@code entityClass}
     * instance via {@link EntityAccess#fromRow} — the same read half {@code
     * CrudExecutor.get} uses, including the snapshot refresh: each materialized entity's
     * {@link EntityAccess#refreshSnapshot} is called right after {@code fromRow}, exactly like {@code
     * CrudExecutor.get}/{@code list}. The result set MUST carry every entity column, including
     * {@code id} (typical shape: {@code SELECT *} or a full column list); a partial row is rejected
     * rather than silently producing a partially-hydrated entity.
     *
     * @param <E>         the entity type {@code entityClass} names
     * @param entityClass the entity class each result row is materialized into
     * @param sql         the query text, with {@code ?} bind-parameter placeholders
     * @param params      the bind values, positional, matching {@code sql}'s placeholders
     * @return every result row, materialized into an {@code entityClass} instance
     * @throws KekropDatabaseException wrapping any {@link SQLException}, if {@code entityClass} is not a
     *                                 registered entity, or — addressed by
     *                                 {@code entityClass} and carrying the "queryAs requires the full
     *                                 entity row" hint — if {@link EntityAccess#fromRow} fails because a
     *                                 required column is missing from the result set
     * @throws NullPointerException    if {@code entityClass}, {@code sql} or {@code params} is
     *                                 {@code null}
     */
    public <E extends KekropEntity> @NotNull List<@NotNull E> queryAs(
            @NotNull Class<E> entityClass,
            @NotNull String sql,
            @Nullable Object @NotNull [] params) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(params, "params");
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);

        return Objects.requireNonNull(
                transactionContext.withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        bindParams(ps, params);
                        try (ResultSet rs = ps.executeQuery()) {
                            List<E> entities = new ArrayList<>();
                            while (rs.next()) {
                                entities.add(materialize(access, entityClass, rs, sql));
                            }
                            return entities;
                        }
                    } catch (SQLException e) {
                        throw wrapSqlException(e, sql);
                    }
                }),
                "the ConnectionCallback for queryAs() always returns a List, never null");
    }

    /**
     * Runs {@code sql} as an update/DDL statement and returns the number of affected rows. Unlike
     * {@code CrudExecutor}'s by-id UPDATE/DELETE contract, {@code 0} affected rows is a normal outcome
     * here — the raw lane never second-guesses user-written SQL.
     *
     * @param sql    the update/DDL text, with {@code ?} bind-parameter placeholders
     * @param params the bind values, positional, matching {@code sql}'s placeholders
     * @return the number of affected rows
     * @throws KekropDatabaseException wrapping any {@link SQLException}
     * @throws NullPointerException    if {@code sql} or {@code params} is {@code null}
     */
    public int execute(@NotNull String sql, @Nullable Object @NotNull [] params) {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(params, "params");

        return Objects.requireNonNull(
                transactionContext.withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        bindParams(ps, params);
                        return ps.executeUpdate();
                    } catch (SQLException e) {
                        throw wrapSqlException(e, sql);
                    }
                }),
                "the ConnectionCallback for execute() always returns an int, never null");
    }

    /**
     * Binds every element of {@code params} in order: a non-{@code null} value goes
     * through {@link PreparedStatement#setObject(int, Object)} as-is; a {@code null} value binds an
     * untyped SQL {@code NULL} via {@link PreparedStatement#setNull(int, int)} with {@link Types#NULL}
     * — the raw lane has no attribute metadata to type it, unlike {@code CrudExecutor}'s bind path.
     */
    private void bindParams(@NotNull PreparedStatement ps, @Nullable Object @NotNull [] params)
            throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            int index = i + 1;
            if (value == null) {
                ps.setNull(index, Types.NULL);
            } else {
                ps.setObject(index, value);
            }
        }
    }

    /**
     * Reads every row of {@code rs} into a {@link KekropRow}, column labels taken from {@link
     * ResultSetMetaData} once and reused for every row. Values are read <b>positionally</b> — {@code
     * rs.getObject(index)}, never {@code rs.getObject(label)} — for two reasons: (1) per JDBC 4.3,
     * by-label {@code getObject} on a result set with duplicate labels (a joined {@code SELECT *} where
     * both sides carry a same-named column) silently returns the first matching column's value for
     * every occurrence of that label, and (2) a computed/expression column without an alias reports an
     * empty label, on which by-label {@code getObject("")} throws — a query that otherwise executed
     * successfully. Reading by index is immune to both. The label list itself is still passed through to
     * {@link KekropRow}'s constructor unmodified, duplicates included, so it — not this method — is the
     * single place that decides duplicate-label semantics (see its Javadoc).
     */
    private @NotNull List<@NotNull KekropRow> readRows(@NotNull ResultSet rs) throws SQLException {
        ResultSetMetaData metaData = rs.getMetaData();
        int columnCount = metaData.getColumnCount();
        List<String> columnLabels = new ArrayList<>(columnCount);
        for (int i = 1; i <= columnCount; i++) {
            columnLabels.add(metaData.getColumnLabel(i));
        }

        List<KekropRow> rows = new ArrayList<>();
        while (rs.next()) {
            List<Object> columnValues = new ArrayList<>(columnCount);
            for (int i = 1; i <= columnCount; i++) {
                columnValues.add(rs.getObject(i));
            }
            rows.add(new KekropRow(columnLabels, columnValues));
        }
        return rows;
    }

    /**
     * Materializes one entity from {@code row}'s current position, translating a {@link SQLException}
     * raised by {@link EntityAccess#fromRow} into an addressed {@link KekropDatabaseException} rather
     * than the generic SQL-text wrapping of {@link #wrapSqlException} (this failure is diagnosed
     * against the caller-selected {@code sql}, not a JDBC-level statement failure). A missing entity
     * column is the <em>typical</em> cause {@link EntityAccess#fromRow} reports this way — implementations
     * read columns by name, and a column-not-found is the shape a driver commonly reports as
     * an {@link SQLException} — but it is not the only possible one (e.g. a value-conversion failure or a
     * mid-read connection error), so the message states it as a hint alongside the original {@code
     * SQLException}'s own message, never as an asserted fact, and carries {@code sql} so the caller can
     * see exactly which columns the query selected.
     */
    private <E extends KekropEntity> @NotNull E materialize(
            @NotNull EntityAccess<E> access,
            @NotNull Class<E> entityClass,
            @NotNull ResultSet row,
            @NotNull String sql) {
        try {
            E entity = access.fromRow(row);
            // Snapshot refresh point: after a read, as in CrudExecutor.get/list, so an entity
            // materialized through queryAs() carries the same last-synchronized snapshot a later
            // save()
            // (UPDATE branch) relies on.
            access.refreshSnapshot(entity);
            return entity;
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "queryAs() failed to materialize entity class '"
                            + entityClass.getName()
                            + "' from a "
                            + "result row of SQL: "
                            + sql
                            + " — "
                            + e.getMessage()
                            + ". This typically means "
                            + "a required entity column is missing from the result set: queryAs requires the "
                            + "full entity row (every entity column, including 'id'); use query() instead for "
                            + "a partial selection. If the result set does carry every column, see the cause "
                            + "for the underlying driver failure.",
                    e);
        }
    }

    private static @NotNull KekropDatabaseException wrapSqlException(
            @NotNull SQLException e, @NotNull String sql) {
        return new KekropDatabaseException("Raw SQL operation failed. SQL: " + sql, e);
    }
}
