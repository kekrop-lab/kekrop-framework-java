package org.kekrop.database.core.crud;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.KekropRowNotFoundException;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.paging.KekropPage;

/**
 * The neutral CRUD executor ({@code DATABASE-CORE-CRUD-1}): builds SQL via the
 * {@link Dialect} and executes it strictly through {@link PreparedStatement} bind parameters — no value
 * interpolation anywhere. Covers insert, update, select-by-id, count and delete: the machinery the
 * handler-generated contract methods call.
 *
 * <p><b>One instance per open {@code KekropDatabase}.</b> It needs that instance's {@link Dialect},
 * {@link TransactionContext} and table-name prefix, all supplied at construction. Every
 * operation routes through {@link TransactionContext#withConnection}, the single execution point;
 * no connection is opened any other way.
 *
 * <p>Save semantics: {@code DATABASE-CORE-CRUD-2}.
 *
 * <p>Affected-rows contract: {@code DATABASE-CORE-CRUD-18}.
 *
 * <p>Optimistic locking: {@code DATABASE-CORE-LOCKING-3}.
 *
 * <p>DELETE and the version: {@code DATABASE-CORE-LOCKING-5}.
 *
 * <p>The {@code notNull} pre-check: {@code DATABASE-CORE-CRUD-8}.
 *
 * <p>External id generation: {@code DATABASE-CORE-EXTERNALID-1}, {@code DATABASE-CORE-EXTERNALID-2}.
 *
 * <p>Lifecycle hooks and the snapshot seam: {@code DATABASE-CORE-HOOKS-2}, {@code DATABASE-CORE-HOOKS-5}.
 * {@link #insert}, {@link #update} and {@link #delete}/{@link #deleteIfExists} (the latter two sharing
 * the same {@code @BeforeDelete} invocation via {@code deleteInternal}) each run the matching
 * {@code @BeforeInsert}/{@code @BeforeUpdate}/{@code @BeforeDelete} hook via {@link EntityAccess}, on the
 * caller's thread, in the caller's {@code db.transaction(...)} when one is bound and outside any
 * transaction otherwise (a hook never opens one; a write it performs is then not atomic with the
 * triggering write, DATABASE-CORE-HOOKS-7), and — for insert/
 * update — strictly before the {@code notNull} pre-check above, so a hook can fill a {@code notNull}
 * attribute before that check would otherwise reject it; a hook that changes {@link KekropEntity#id}
 * fails fast, naming the entity class and both id values. {@link EntityAccess#refreshSnapshot} is called
 * at exactly three points — after a read ({@link #get}/{@link #list}), after a successful INSERT, after a
 * successful UPDATE — unconditionally, never behind a conditional check for whether the entity declares
 * {@code @BeforeUpdate}: an entity that does not pays nothing only because {@link EntityAccess}'s default
 * for every one of these methods is a no-op, not because this executor branches around the call.
 *
 * <p>Physical table name: {@code DATABASE-CORE-CRUD-9}.
 *
 * <p>SQL text is rebuilt on every call.
 *
 * <p>Paged read: {@code DATABASE-CORE-QUERY-4}.
 *
 * <p>Paged read with total: {@code DATABASE-CORE-QUERY-7}, {@code DATABASE-CORE-QUERY-8}.
 *
 * <p>Query timing: {@code DATABASE-CORE-METRICS-5}.
 */
public final class CrudExecutor {

    private static final @NotNull String QUERY_TIMER_NAME = "db.client.operations";
    private static final @NotNull String TAG_OPERATION = "operation";
    private static final @NotNull String TAG_TABLE = "table";
    private static final @NotNull String TAG_OUTCOME = "outcome";
    private static final @NotNull String OPERATION_SELECT = "select";
    private static final @NotNull String OPERATION_INSERT = "insert";
    private static final @NotNull String OPERATION_UPDATE = "update";
    private static final @NotNull String OPERATION_DELETE = "delete";
    private static final @NotNull String OUTCOME_SUCCESS = "success";
    private static final @NotNull String OUTCOME_ERROR = "error";

    /**
     * The implicit, framework-owned optimistic-locking version column's fixed logical/column name
     * — the same literal {@code "version"} the handler bakes into {@link
     * TableMeta#attributes()} (see {@code TableHandler.VERSION_ATTRIBUTE_NAME}, kekrop-database-handler);
     * duplicated here rather than shared, since core has no compile dependency on the handler.
     */
    private static final String VERSION_ATTRIBUTE_NAME = "version";

    /**
     * The implicit, framework-owned row-creation-instant column's fixed logical/column name
     * — the same literal {@code "created_at"} the handler bakes into {@link
     * TableMeta#attributes()} when {@code @Table(createdAt = true)}; duplicated here rather than shared,
     * same rationale as {@link #VERSION_ATTRIBUTE_NAME}. Used only to select which per-attribute bind
     * slot the {@code createdAtOverride} value applies to ({@link #bindSlots}) — never to DECIDE whether
     * a table has this column at all; that decision is {@link AttributeMeta#createdAtColumn()}, never
     * the name.
     */
    private static final String CREATED_AT_ATTRIBUTE_NAME = "created_at";

    /**
     * The implicit, framework-owned row-last-write-instant column's fixed logical/column name
     * — the same literal {@code "updated_at"} the handler bakes into {@link TableMeta#attributes()} when
     * {@code @Table(updatedAt = true)}; duplicated here rather than shared, same rationale as {@link
     * #VERSION_ATTRIBUTE_NAME}. Same bind-slot-selection-only role as {@link
     * #CREATED_AT_ATTRIBUTE_NAME}.
     */
    private static final String UPDATED_AT_ATTRIBUTE_NAME = "updated_at";

    /**
     * The implicit, framework-owned opaque-public-id column's fixed logical/column name
     * — the same literal {@code "external_id"} the handler bakes into {@link
     * TableMeta#attributes()} when {@code @Table(externalId = true)}; duplicated here rather than shared,
     * same rationale as {@link #VERSION_ATTRIBUTE_NAME}. Used only to select
     * which per-attribute bind slot {@link #insert}'s generated value applies to ({@link #bindSlots}) —
     * never to decide whether a table has this column at all; that decision is {@link
     * AttributeMeta#externalIdColumn()} ({@link #hasExternalIdColumn}), never the name.
     */
    private static final String EXTERNAL_ID_ATTRIBUTE_NAME = "external_id";

    private final @NotNull Dialect dialect;
    private final @NotNull TransactionContext transactionContext;
    private final @NotNull String tableNamePrefix;
    // One instance per CrudExecutor, matching its "one instance per open KekropDatabase" scope: the
    // generator's monotonicity counter (see UuidV7Generator) needs exactly that lifetime to mean
    // anything.
    private final @NotNull UuidV7Generator externalIdGenerator = new UuidV7Generator();

    /**
     * Creates the executor of one open database.
     *
     * @param dialect            the dialect that builds every SQL statement, never {@code null}
     * @param transactionContext the execution point every operation runs through, never {@code null}
     * @param tableNamePrefix    the runtime table-name prefix prepended to every logical table name
     *                           (may be empty), never {@code null}
     * @throws NullPointerException if any argument is {@code null}
     */
    public CrudExecutor(
            @NotNull Dialect dialect,
            @NotNull TransactionContext transactionContext,
            @NotNull String tableNamePrefix) {
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.transactionContext = Objects.requireNonNull(transactionContext, "transactionContext");
        this.tableNamePrefix = Objects.requireNonNull(tableNamePrefix, "tableNamePrefix");
    }

    /**
     * Runs {@code action} — a caller's {@link TransactionContext#withConnection} call — and records
     * exactly one {@code db.client.operations} timing for it, tagged {@code operation}/{@code table}
     * (both caller-supplied) and {@code outcome} (this method's own verdict: {@code success} if {@code
     * action} returns, {@code error} if it throws). See the class Javadoc's "Query timing" paragraph.
     *
     * <p>{@code operation}/{@code table} decide {@code outcome}'s own {@link KekropMetrics#timer}
     * identity, so the tagged timer can only be resolved AFTER {@code action} has actually run (never
     * before, the way the other two tags could be) — this method's own reason to exist rather than
     * having each call site call {@code KekropMetrics.timer(...).record(...)} directly.
     *
     * @param <T>       the type {@code action} produces
     * @param operation one of {@link #OPERATION_SELECT}/{@link #OPERATION_INSERT}/{@link
     *                  #OPERATION_UPDATE}/{@link #OPERATION_DELETE}
     * @param meta      the table the statement runs against; its logical name ({@link TableMeta#name()},
     *                  never SQL text or a bind value) tags the timer
     * @param action    the DB round trip to run and time
     * @return {@code action}'s own result
     * @throws KekropDatabaseException if {@code action} does; a database rejection of malformed JSON on a
     *                                 table with {@code JSONB} columns is re-addressed first
     *                                 ({@link #translateInvalidJson})
     * @throws RuntimeException        any other unchecked exception {@code action} throws, unchanged
     */
    private <T> T timed(
            @NotNull String operation, @NotNull TableMeta meta, @NotNull Supplier<T> action) {
        String table = meta.name();
        long startNanos = System.nanoTime();
        boolean success = true;
        try {
            return action.get();
        } catch (KekropDatabaseException e) {
            success = false;
            throw translateInvalidJson(meta, e);
        } catch (RuntimeException e) {
            success = false;
            throw e;
        } finally {
            Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
            KekropMetrics.timer(
                            QUERY_TIMER_NAME,
                            TAG_OPERATION,
                            operation,
                            TAG_TABLE,
                            table,
                            TAG_OUTCOME,
                            success ? OUTCOME_SUCCESS : OUTCOME_ERROR)
                    .record(elapsed);
        }
    }

    /**
     * Re-addresses a PostgreSQL "invalid text representation" failure on a table that has {@code JSONB}
     * columns ({@code DATABASE-CORE-CRUD-19}): the database is what rejects a malformed document, and its
     * message names neither the table nor the column. A typed bind of every other column type cannot raise
     * this state, so on such a table it is a JSON rejection. When several {@code JSONB} columns exist the
     * message lists all of them, because the server does not say which value it refused.
     *
     * @param meta    the table the failed statement ran against
     * @param failure the failure the statement raised
     * @return {@code failure} itself unless its cause is an {@link SQLException} in an invalid-JSON state
     *         and {@code meta} has a {@code JSONB} column; otherwise a new exception naming the table and
     *         its {@code JSONB} columns, with that {@link SQLException} as its cause
     */
    private @NotNull KekropDatabaseException translateInvalidJson(
            @NotNull TableMeta meta, @NotNull KekropDatabaseException failure) {
        if (!(failure.getCause() instanceof SQLException sql)
                || !isInvalidJsonState(sql.getSQLState())) {
            return failure;
        }
        List<String> jsonbColumns = new ArrayList<>();
        for (AttributeMeta attribute : meta.attributes()) {
            if (attribute.type() == ColumnType.JSONB) {
                jsonbColumns.add(attribute.name());
            }
        }
        if (jsonbColumns.isEmpty()) {
            return failure;
        }
        return new KekropDatabaseException(
                "Table '"
                        + physicalTableName(meta)
                        + "', JSONB column(s) "
                        + jsonbColumns
                        + ": the database "
                        + "rejected a value that is not valid JSON ("
                        + sql.getMessage()
                        + ").",
                sql);
    }

    /** 22P02 invalid_text_representation (PostgreSQL's jsonb input) and 22032 invalid_json_text. */
    private static boolean isInvalidJsonState(@Nullable String sqlState) {
        return "22P02".equals(sqlState) || "22032".equals(sqlState);
    }

    /**
     * Persists {@code entity}: INSERT if {@link KekropEntity#id} is {@code null} (writing the
     * DB-assigned id back into {@code entity} via the {@link EntityAccess} seam), full-row UPDATE by id
     * otherwise.
     *
     * @param <E>    the entity type
     * @param entity the entity to persist, never {@code null}
     * @throws NullPointerException               if {@code entity} is {@code null}
     * @throws KekropConstraintViolationException if a {@code notNull} attribute is currently {@code
     *                                             null} after the {@code @BeforeInsert}/{@code
     *                                             @BeforeUpdate} hook ran
     * @throws KekropOptimisticLockException      if the UPDATE branch affects 0 rows (the row was changed
     *                                             or deleted since the entity was last synchronized, or
     *                                             the entity was never synchronized)
     * @throws KekropDatabaseException            if the hook changed {@link KekropEntity#id}, the entity
     *                                             class is not registered, or on any underlying JDBC
     *                                             failure
     */
    public <E extends KekropEntity> void save(@NotNull E entity) {
        Objects.requireNonNull(entity, "entity");
        if (entity.id() == null) {
            insert(entity);
        } else {
            update(entity);
        }
    }

    /**
     * Deletes {@code entity}'s persisted row, resolved by {@link KekropEntity#id}.
     *
     * @param <E>    the entity type
     * @param entity the entity to delete, never {@code null}
     * @throws NullPointerException        if {@code entity} is {@code null}
     * @throws KekropRowNotFoundException  if the DELETE affects 0 rows — no row with this id exists
     * @throws KekropDatabaseException     if {@code entity.id} is {@code null} (never persisted), the
     *                                     {@code @BeforeDelete} hook changed the id, the entity class is
     *                                     not registered, or on any underlying JDBC failure
     */
    public <E extends KekropEntity> void delete(@NotNull E entity) {
        Objects.requireNonNull(entity, "entity");
        int affected = deleteInternal(entity);
        if (affected == 0) {
            throw new KekropRowNotFoundException(
                    classOf(entity),
                    Objects.requireNonNull(
                            entity.id(), "entity.id() must be non-null past deleteInternal()"));
        }
    }

    /**
     * Deletes {@code entity}'s persisted row, resolved by {@link KekropEntity#id}, and reports
     * whether a row was actually there to delete — the idempotent counterpart of {@link
     * #delete}. Unlike {@link #delete}, this method constructs no exception at all on the "already
     * gone" path: it reports that outcome via the return value instead.
     *
     * @param <E>    the entity type
     * @param entity the entity to delete, never {@code null}
     * @return {@code true} if a persisted row existed and was deleted, {@code false} if no row with
     *     this id existed
     * @throws NullPointerException    if {@code entity} is {@code null}
     * @throws KekropDatabaseException if {@code entity.id} is {@code null} (never persisted), the
     *                                 {@code @BeforeDelete} hook changed the id, the entity class is not
     *                                 registered, or on any underlying JDBC failure
     */
    public <E extends KekropEntity> boolean deleteIfExists(@NotNull E entity) {
        Objects.requireNonNull(entity, "entity");
        return deleteInternal(entity) > 0;
    }

    /**
     * The shared delete path behind both {@link #delete} and {@link #deleteIfExists}: the
     * {@code id == null} fail-fast, then the {@code @BeforeDelete} hook, then {@link
     * #verifyHookDidNotChangeId}, then the DELETE statement — in that exact order.
     * Returns the number of affected rows (0 or 1, an id-keyed
     * DELETE never matches more than one row) rather than deciding what a zero-rows result means —
     * that decision is each caller's own (throw vs. report {@code false}).
     */
    private <E extends KekropEntity> int deleteInternal(@NotNull E entity) {
        Long id = entity.id();
        if (id == null) {
            throw new KekropDatabaseException(
                    "Cannot delete entity of class '"
                            + entity.getClass().getName()
                            + "': id() is null — "
                            + "the entity was never persisted (save() was never called on it).");
        }

        Class<E> entityClass = classOf(entity);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);
        // The hook runs before the delete is issued, in the caller's db.transaction(...) if one is
        // bound
        // and outside any transaction otherwise (DATABASE-CORE-HOOKS-7; invocation contract).
        access.beforeDelete(entity);
        verifyHookDidNotChangeId(entityClass, id, entity.id());

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        DmlStatement statement = dialect.deleteSql(physicalTableName(meta), meta);

        Supplier<Integer> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                id,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null);
                                        return ps.executeUpdate();
                                    }
                                }),
                                "the ConnectionCallback for deleteInternal()'s DELETE always returns an int, never null");
        return timed(OPERATION_DELETE, meta, action);
    }

    /**
     * The fixed internal batch size of the hooked delete-by-condition path: how many matching rows are read,
     * locked and held in memory at once. Not configurable and not public contract
     * ({@code DATABASE-CORE-DELETE-4}).
     */
    static final int DELETE_BATCH_SIZE = 500;

    /**
     * {@code KekropQuery.delete()}'s execution: deletes every row matching {@code where} and returns how many.
     * An access that declares no {@code @BeforeDelete} hook takes one {@code DELETE} statement; any other
     * (including a hand-written access that does not say) takes the batched read-hook-delete path in one
     * transaction, the caller's when bound, else one opened here ({@code DATABASE-CORE-DELETE-1},
     * {@code DATABASE-CORE-DELETE-2}, {@code DATABASE-CORE-DELETE-5}). Package-private: its one caller is
     * {@link ReadQuery#delete}, which has validated the chain.
     */
    <E extends KekropEntity> long deleteWhere(
            @NotNull Class<E> entityClass, @NotNull ResolvedWhere where) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(where, "where");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);
        if (!access.declaresBeforeDelete()) {
            // One statement is atomic by itself, so it needs no transaction of its own.
            return deleteWhereStatement(meta, where);
        }
        Supplier<Long> work = () -> deleteWhereBatched(entityClass, meta, access, where);
        if (transactionContext.isTransactionBound()) {
            return Objects.requireNonNull(work.get());
        }
        return Objects.requireNonNull(
                transactionContext.transaction(work),
                "the delete's transaction work always returns a count, never null");
    }

    private long deleteWhereStatement(@NotNull TableMeta meta, @NotNull ResolvedWhere where) {
        DmlStatement statement =
                dialect.deleteWhereSql(physicalTableName(meta), meta, where.predicate());
        Supplier<Long> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                null,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        return (long) ps.executeUpdate();
                                    }
                                }),
                                "the ConnectionCallback for the delete-by-condition statement always returns a count, never null");
        return timed(OPERATION_DELETE, meta, action);
    }

    /**
     * Reads and locks up to {@link #DELETE_BATCH_SIZE} matching rows, runs the hook on each, deletes that batch
     * by id, and repeats until no matching row is left. A batch's entities are unreachable once the loop body
     * ends, so memory is bounded by the batch size ({@code DATABASE-CORE-DELETE-3}). The next read cannot
     * return a deleted row again, so no offset is needed.
     */
    private <E extends KekropEntity> long deleteWhereBatched(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull ResolvedWhere where) {
        long deleted = 0;
        while (true) {
            // The batch lives only inside deleteNextBatch, so this frame holds no entity of an
            // earlier batch
            // while the next one is read.
            int affected = deleteNextBatch(entityClass, meta, access, where);
            if (affected == 0) {
                return deleted;
            }
            deleted += affected;
        }
    }

    /** Reads, hooks and deletes one batch; returns the rows deleted, 0 when no matching row is left. */
    private <E extends KekropEntity> int deleteNextBatch(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull ResolvedWhere where) {
        List<E> batch = readLockedBatch(meta, access, where);
        if (batch.isEmpty()) {
            return 0;
        }
        List<Long> ids = new ArrayList<>(batch.size());
        for (E entity : batch) {
            Long id =
                    Objects.requireNonNull(entity.id(), "a row read from the table carries its id");
            access.beforeDelete(entity);
            verifyHookDidNotChangeId(entityClass, id, entity.id());
            ids.add(id);
        }
        int affected = deleteByIds(meta, ids);
        if (affected == 0) {
            // The rows are locked by this transaction, so this cannot happen; failing beats looping
            // forever.
            throw new KekropDatabaseException(
                    "delete() on entity class '"
                            + entityClass.getName()
                            + "' read and locked "
                            + ids.size()
                            + " rows but their DELETE by id affected none.");
        }
        return affected;
    }

    /**
     * One batch of the matching rows, locked until the transaction ends. The row limit is part of the
     * statement's own text ({@link Dialect#lockedBatchSelectSql}), so only the rows returned are locked and
     * fetched, whatever the driver does ({@code DATABASE-CORE-DIALECT-28}).
     */
    private <E extends KekropEntity> @NotNull List<E> readLockedBatch(
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull ResolvedWhere where) {
        DmlStatement statement =
                dialect.lockedBatchSelectSql(
                        physicalTableName(meta), meta, where.predicate(), DELETE_BATCH_SIZE);
        Supplier<List<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                null,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet rows = ps.executeQuery()) {
                                            List<E> batch = new ArrayList<>();
                                            while (rows.next()) {
                                                E entity = access.fromRow(rows);
                                                // Snapshot refresh point 1/3: after a read.
                                                access.refreshSnapshot(entity);
                                                batch.add(entity);
                                            }
                                            return batch;
                                        }
                                    }
                                }),
                                "the ConnectionCallback for the delete's locking read always returns a list, never null");
        return timed(OPERATION_SELECT, meta, action);
    }

    /** Deletes the rows with {@code ids} by the by-id statement as one JDBC batch; returns the rows deleted. */
    private int deleteByIds(@NotNull TableMeta meta, @NotNull List<@NotNull Long> ids) {
        DmlStatement statement = dialect.deleteSql(physicalTableName(meta), meta);
        Supplier<Integer> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        for (Long id : ids) {
                                            bindSlots(
                                                    connection,
                                                    ps,
                                                    statement,
                                                    meta,
                                                    null,
                                                    null,
                                                    id,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    null);
                                            ps.addBatch();
                                        }
                                        int total = 0;
                                        for (int count : ps.executeBatch()) {
                                            // SUCCESS_NO_INFO (negative): the driver did not report
                                            // a count; the row is locked, so the
                                            // by-id delete removed exactly one.
                                            total += count < 0 ? 1 : count;
                                        }
                                        return total;
                                    }
                                }),
                                "the ConnectionCallback for the batch delete always returns a count, never null");
        return timed(OPERATION_DELETE, meta, action);
    }

    /**
     * Looks up the entity of type {@code entityClass} with the given id.
     *
     * @param <E>         the entity type
     * @param entityClass the entity type to look up
     * @param id          the surrogate id to look up
     * @return the materialized entity, or {@link Optional#empty()} if no row with this id exists
     * @throws NullPointerException    if {@code entityClass} or {@code id} is {@code null}
     * @throws KekropDatabaseException if {@code entityClass} is not registered, or on any underlying
     *                                 JDBC failure
     */
    public <E extends KekropEntity> @NotNull Optional<E> get(
            @NotNull Class<E> entityClass, @NotNull Long id) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(id, "id");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);
        DmlStatement statement = dialect.selectByIdSql(physicalTableName(meta), meta);

        Supplier<Optional<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                id,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet row = ps.executeQuery()) {
                                            if (!row.next()) {
                                                return Optional.empty();
                                            }
                                            E entity = access.fromRow(row);
                                            // Snapshot refresh point 1/3: after a read.
                                            access.refreshSnapshot(entity);
                                            return Optional.of(entity);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for get() always returns an Optional, never null");
        return timed(OPERATION_SELECT, meta, action);
    }

    /**
     * Looks up the entity of type {@code entityClass} whose framework-owned {@link
     * org.kekrop.database.Table#externalId external id} equals {@code externalId}
     * — the counterpart of {@link #get(Class, Long)} for the opaque public id, backing {@code
     * KekropTableController#getByExternalId}.
     *
     * <p>Routed through the {@link #list} machinery: {@code external_id} is unique by construction
     * (framework-owned unique index), so a {@code WHERE external_id = ?} lookup (rendered by the same
     * {@link Dialect#pagedSelectSql} as every other filtered read, via {@link WherePredicate}/{@link
     * ResolvedWhere}) matches at most one row; this method takes the first result, if any.
     *
     * @param <E>         the entity type
     * @param entityClass the entity type to look up
     * @param externalId  the entity's external id, the canonical 36-char lowercase hyphenated string
     * @return the materialized entity, or {@link Optional#empty} if no row with this external id exists
     * @throws NullPointerException    if {@code entityClass} or {@code externalId} is {@code null}
     * @throws KekropDatabaseException if {@code entityClass}'s table does not have the {@code
     *                                 Table#externalId} flag set — never an empty {@link Optional},
     *                                 which would hide a misconfiguration behind the ordinary "not found"
     *                                 outcome — if {@code entityClass} is not registered, or on any
     *                                 underlying JDBC failure
     */
    public <E extends KekropEntity> @NotNull Optional<E> getByExternalId(
            @NotNull Class<E> entityClass, @NotNull String externalId) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(externalId, "externalId");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        if (!hasExternalIdColumn(meta)) {
            throw new KekropDatabaseException(
                    "getByExternalId(String) was called for entity class '"
                            + entityClass.getName()
                            + "', whose table does not carry the framework-owned external_id column — set "
                            + "Table#externalId() = true on this entity to enable external-id lookup.");
        }
        WherePredicate predicate =
                new WherePredicate.Comparison(
                        EXTERNAL_ID_ATTRIBUTE_NAME, WherePredicate.Operator.EQ, 0);
        ResolvedWhere where = new ResolvedWhere(predicate, List.of(externalId));
        List<E> matches = list(entityClass, List.of(), null, where);
        return matches.isEmpty() ? Optional.empty() : Optional.of(matches.getFirst());
    }

    /**
     * The number of persisted rows for {@code entityClass}'s table, unfiltered. Delegates to {@link
     * #count(Class, ResolvedWhere)} with no filter.
     *
     * @param <E>         the entity type
     * @param entityClass the entity type to count
     * @return the number of persisted rows
     * @throws NullPointerException    if {@code entityClass} is {@code null}
     * @throws KekropDatabaseException if {@code entityClass} is not registered, or on any underlying
     *                                 JDBC failure
     */
    public <E extends KekropEntity> long count(@NotNull Class<E> entityClass) {
        return count(entityClass, null);
    }

    /**
     * The number of rows matching {@code where} for {@code entityClass}'s table, or every
     * row when {@code where} is {@code null} — the {@code KekropQuery.count} terminal's job, routed
     * here by {@link ReadQuery#count}. Package-private: {@code where} carries the core-internal {@link
     * ResolvedWhere}, which never crosses the api boundary, mirroring {@link #list}'s own {@code page}
     * parameter.
     */
    <E extends KekropEntity> long count(
            @NotNull Class<E> entityClass, @Nullable ResolvedWhere where) {
        Objects.requireNonNull(entityClass, "entityClass");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        DmlStatement statement =
                dialect.countSql(
                        physicalTableName(meta), meta, where != null ? where.predicate() : null);

        Supplier<Long> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                null,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet row = ps.executeQuery()) {
                                            if (!row.next()) {
                                                throw new KekropDatabaseException(
                                                        "count() query for entity class '"
                                                                + entityClass.getName()
                                                                + "' returned no rows.");
                                            }
                                            return row.getLong(1);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for count() always returns a long, never null");
        return timed(OPERATION_SELECT, meta, action);
    }

    /**
     * The paged, sorted read chain's terminal execution: lists every row of {@code
     * entityClass}'s table matching {@code sortKeys} (already resolved to physical columns) and, when
     * {@code page} is non-{@code null}, restricted to that page.
     *
     * <p><b>Package-private, not {@code public}.</b> Unlike {@link #save}/{@link #delete}/{@link
     * #get}/{@link #count}, which handler-generated code calls from an arbitrary user package, this
     * method's only caller is {@link ReadQuery#fetch} in this package: listing is exposed exclusively
     * through {@code KekropQuery}/{@code KekropTableController}. A {@code public} signature carrying the
     * package-private {@link PageSpec} would leak it to callers that cannot construct a matching call.
     *
     * @param <E>         the entity type
     * @param entityClass the entity type to list
     * @param sortKeys    the caller's resolved sort keys, in priority order; may be empty — the {@code
     *                    id} determinism rule (below) guarantees the statement actually sent to the
     *                    {@link Dialect} never is
     * @param page        the page restriction, or {@code null} to fetch the whole (sorted) table; its
     *                    arguments were already validated when the {@link PageSpec} was built
     * @param where       the resolved where-filter, or {@code null} for no filter
     * @return every matching row, fully materialized, in the resolved sort order
     */
    <E extends KekropEntity> @NotNull List<E> list(
            @NotNull Class<E> entityClass,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable PageSpec page,
            @Nullable ResolvedWhere where) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(sortKeys, "sortKeys");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);

        List<SortKey> effectiveSortKeys = withIdSortKey(sortKeys);
        DmlStatement statement =
                dialect.pagedSelectSql(
                        physicalTableName(meta),
                        meta,
                        effectiveSortKeys,
                        page != null,
                        where != null ? where.predicate() : null);

        Supplier<List<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                page,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet rows = ps.executeQuery()) {
                                            List<E> results = new ArrayList<>();
                                            while (rows.next()) {
                                                E entity = access.fromRow(rows);
                                                // Snapshot refresh point 1/3: after a read.
                                                access.refreshSnapshot(entity);
                                                results.add(entity);
                                            }
                                            return List.copyOf(results);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for list() always returns a List, never null");
        return timed(OPERATION_SELECT, meta, action);
    }

    /**
     * {@code KekropQuery.fetchPage}'s terminal execution: one page's rows AND the
     * total row count matching {@code where} (or every row, absent one) TOGETHER, from ONE statement
     * ({@link Dialect#pagedSelectWithTotalSql}) — see that method's own Javadoc for the exact SQL shape
     * and the reserved {@link Dialect#COUNT_TOTAL_COLUMN_ALIAS} result column the total travels.
     *
     * <p><b>The past-the-end fallback (the only two-statement path).</b> A page past the end of the
     * matching rows returns zero rows from the windowed statement, so its {@code COUNT(*) OVER} value
     * is never observed; this method then issues a second, plain {@link Dialect#countSql} call over the
     * IDENTICAL {@code where} restriction, inside the SAME {@link TransactionContext#withConnection}
     * callback (hence the same connection/transaction) — so it cannot disagree with the (correctly
     * empty) page returned alongside it.
     *
     * <p>Package-private, not {@code public}, for the same reason as {@link #list}: this method's only caller is
     * {@link ReadQuery#fetchPage}, in this
     * same package.
     *
     * @param <E>         the entity type
     * @param entityClass the entity type to list
     * @param sortKeys    the caller's resolved sort keys, in priority order; may be empty — the {@code
     *                    id} determinism rule (below) guarantees the statement actually sent to the
     *                    {@link Dialect} never is
     * @param page        the page restriction — never {@code null}, unlike {@link #list}'s own optional
     *                    {@code page} (a {@code fetchPage} call always names one); its arguments were
     *                    already validated when the {@link PageSpec} was built, so this method does not
     *                    re-check them
     * @param where       the resolved where-filter, or {@code null} for no filter
     * @return the requested page: its rows (fully materialized, in the resolved sort order; empty past
     *         the end of the matching rows) plus the total matching row count
     * @throws KekropDatabaseException if the past-the-end fallback count statement returns no row
     */
    <E extends KekropEntity> @NotNull KekropPage<E> fetchPage(
            @NotNull Class<E> entityClass,
            @NotNull List<@NotNull SortKey> sortKeys,
            @NotNull PageSpec page,
            @Nullable ResolvedWhere where) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(sortKeys, "sortKeys");
        Objects.requireNonNull(page, "page");

        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);

        List<SortKey> effectiveSortKeys = withIdSortKey(sortKeys);
        DmlStatement statement =
                dialect.pagedSelectWithTotalSql(
                        physicalTableName(meta),
                        meta,
                        effectiveSortKeys,
                        where != null ? where.predicate() : null);

        Supplier<KekropPage<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    List<E> results = new ArrayList<>();
                                    long total = -1L;
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                page,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet rows = ps.executeQuery()) {
                                            while (rows.next()) {
                                                E entity = access.fromRow(rows);
                                                // Snapshot refresh point 1/3: after a read.
                                                access.refreshSnapshot(entity);
                                                results.add(entity);
                                                if (total < 0) {
                                                    total =
                                                            rows.getLong(
                                                                    Dialect
                                                                            .COUNT_TOTAL_COLUMN_ALIAS);
                                                }
                                            }
                                        }
                                    }
                                    if (total < 0) {
                                        // Past-the-end fallback: the windowed statement above
                                        // returned zero rows, so its own
                                        // COUNT(*) OVER() value was never observed. A separate
                                        // countSql() call over the identical
                                        // where-filter, inside this SAME connection callback,
                                        // supplies the total instead.
                                        DmlStatement countStatement =
                                                dialect.countSql(
                                                        physicalTableName(meta),
                                                        meta,
                                                        where != null ? where.predicate() : null);
                                        try (PreparedStatement countPs =
                                                connection.prepareStatement(countStatement.sql())) {
                                            bindSlots(
                                                    connection,
                                                    countPs,
                                                    countStatement,
                                                    meta,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    where,
                                                    null,
                                                    null,
                                                    null,
                                                    null);
                                            try (ResultSet countRows = countPs.executeQuery()) {
                                                if (!countRows.next()) {
                                                    throw new KekropDatabaseException(
                                                            "fetchPage()'s past-the-end fallback count() query for entity class '"
                                                                    + entityClass.getName()
                                                                    + "' returned no rows.");
                                                }
                                                total = countRows.getLong(1);
                                            }
                                        }
                                    }
                                    return new KekropPage<>(List.copyOf(results), total);
                                }),
                                "the ConnectionCallback for fetchPage() always returns a KekropPage, never null");
        return timed(OPERATION_SELECT, meta, action);
    }

    /**
     * The determinism rule: {@code sortKeys} unchanged if any entry already targets the surrogate
     * id column, otherwise {@code sortKeys} with {@code id ASC} appended as the last (tiebreaker) key —
     * SQL guarantees no row order without an {@code ORDER BY}, and pages must stay stable even with
     * duplicate sort values across rows.
     */
    private static @NotNull List<@NotNull SortKey> withIdSortKey(
            @NotNull List<@NotNull SortKey> sortKeys) {
        for (SortKey key : sortKeys) {
            if (BindSlot.Id.COLUMN_NAME.equals(key.column())) {
                return sortKeys;
            }
        }
        List<SortKey> withId = new ArrayList<>(sortKeys);
        withId.add(new SortKey(BindSlot.Id.COLUMN_NAME, SortDirection.ASC));
        return List.copyOf(withId);
    }

    private <E extends KekropEntity> void insert(@NotNull E entity) {
        Class<E> entityClass = classOf(entity);
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);

        // The hook runs strictly before the notNull pre-check below, so a @BeforeInsert hook can
        // fill a
        // notNull attribute before that check would otherwise reject it (invocation contract).
        // It runs in the caller's db.transaction(...) if one is bound, outside any transaction
        // otherwise
        // (DATABASE-CORE-HOOKS-7).
        Long idBeforeHook = entity.id();
        access.beforeInsert(entity);
        verifyHookDidNotChangeId(entityClass, idBeforeHook, entity.id());

        checkNotNullAttributes(entityClass, meta, entity, access);

        // An entity whose TableMeta carries the implicit "version" column gets it seeded to the
        // literal 1 on INSERT, via the same BindSlot.Attribute("version") slot the dialect's
        // generic
        // per-attribute loop emits; bindSlots() below special-cases exactly this one name.
        boolean versioned = hasVersionColumn(meta);
        Long versionOverride = versioned ? 1L : null;

        // One Instant.now, truncated to microseconds (the PostgreSQL timestamp resolution
        // — matches KekropEntity#createdAt()/#updatedAt()'s documented contract), reused for both
        // framework-owned timestamp columns on this single write. Computed only when a flag is on.
        boolean stampsCreatedAt = hasCreatedAtColumn(meta);
        boolean stampsUpdatedAt = hasUpdatedAtColumn(meta);
        Instant timestamp =
                stampsCreatedAt || stampsUpdatedAt
                        ? Instant.now().truncatedTo(ChronoUnit.MICROS)
                        : null;
        Instant createdAtOverride = stampsCreatedAt ? timestamp : null;
        Instant updatedAtOverride = stampsUpdatedAt ? timestamp : null;

        // An entity whose TableMeta carries the implicit "external_id" column gets a
        // freshly generated UUIDv7 bound on INSERT, via the same BindSlot.Attribute("external_id")
        // slot
        // the dialect's generic per-attribute loop already emits — bindSlots() below special-cases
        // this
        // one name too, mirroring versionOverride/createdAtOverride/updatedAtOverride above.
        // Generated
        // once per INSERT call (never on the UPDATE branch, which never even carries this bind slot
        // — see
        // update()'s own filtered-TableMeta comment) and written back to the entity only after the
        // INSERT
        // is confirmed, below.
        boolean generatesExternalId = hasExternalIdColumn(meta);
        String externalIdOverride = generatesExternalId ? externalIdGenerator.next() : null;

        DmlStatement statement = dialect.insertSql(physicalTableName(meta), meta);
        Supplier<Long> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(
                                                    statement.sql(),
                                                    new String[] {BindSlot.Id.COLUMN_NAME})) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                entity,
                                                access,
                                                null,
                                                null,
                                                null,
                                                versionOverride,
                                                createdAtOverride,
                                                updatedAtOverride,
                                                externalIdOverride);
                                        ps.executeUpdate();
                                        try (ResultSet keys = ps.getGeneratedKeys()) {
                                            if (!keys.next()) {
                                                throw new KekropDatabaseException(
                                                        "INSERT for entity class '"
                                                                + entityClass.getName()
                                                                + "' did not return a "
                                                                + "generated key via getGeneratedKeys().");
                                            }
                                            return keys.getLong(BindSlot.Id.COLUMN_NAME);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for insert() always returns a long, never null");
        long generatedId = timed(OPERATION_INSERT, meta, action);
        access.writeId(entity, generatedId);
        if (versioned) {
            // Keeps the in-memory entity in sync with the literal 1 just persisted above — mirrors
            // writeId's own "write back only after the write is confirmed" placement.
            access.writeVersion(entity, 1L);
        }
        // Same "write back only after confirmed success" placement as writeId/writeVersion
        // above. Checked against the override values themselves (not the stampsX booleans), so the
        // compiler can see timestamp is non-null on either branch actually taken.
        if (createdAtOverride != null) {
            access.writeCreatedAt(entity, createdAtOverride);
        }
        if (updatedAtOverride != null) {
            access.writeUpdatedAt(entity, updatedAtOverride);
        }
        if (externalIdOverride != null) {
            // Same "write back only after confirmed success" placement as
            // writeId/writeVersion/writeCreatedAt/writeUpdatedAt above — never rewritten again
            // afterward
            // (Table#externalId()'s own immutable-after-INSERT contract; UPDATE never even reaches
            // this
            // field, see update()'s own comment).
            access.writeExternalId(entity, externalIdOverride);
        }
        // Snapshot refresh point 2/3: a successful INSERT — without this, a second save on
        // the just-inserted entity would have no snapshot.
        access.refreshSnapshot(entity);
    }

    private <E extends KekropEntity> void update(@NotNull E entity) {
        Class<E> entityClass = classOf(entity);
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);

        // Same placement rule as insert()'s hook: strictly before the notNull pre-check below, with
        // the
        // same transaction semantics (invocation contract). The hook's own parameter is this
        // entity's snapshot — the seam's "ask an entity for its snapshot" half.
        Long idBeforeHook = entity.id();
        access.beforeUpdate(entity, access.snapshot(entity));
        verifyHookDidNotChangeId(entityClass, idBeforeHook, entity.id());

        checkNotNullAttributes(entityClass, meta, entity, access);
        // save() only reaches update() when entity.id() is non-null (the insert-vs-update branch
        // above
        // this method's sole caller), and the hook check above just confirmed the hook did not
        // change it —
        // this makes that invariant explicit at the point of use instead of leaving a plain
        // @Nullable read
        // for the analyser (and the reader) to re-derive from two other methods.
        Long id =
                Objects.requireNonNull(
                        entity.id(),
                        "update() must only be invoked for an already-persisted entity (non-null id())");

        // Optimistic-locking version check (DATABASE-CORE-LOCKING-3). A table with no "version"
        // attribute is untouched: versioned stays false, currentVersion/newVersion are never read,
        // versionPredicate/versionWhere stay null, and the dialect's plain "WHERE id = ?" statement
        // runs.
        boolean versioned = hasVersionColumn(meta);
        Long currentVersion = versioned ? access.versionValue(entity) : null;
        long newVersion = currentVersion == null ? 1L : currentVersion + 1L;

        // Grown through the Dialect SPI itself (WherePredicate precedent), never string-
        // appended onto the dialect's own SQL text: a NULL current version renders "version IS
        // NULL" (no
        // bind value), a known one renders "version = ?" bound against valueIndex 0 of
        // versionWhere's
        // one-element value list — the same ResolvedWhere/BindSlot.WhereValue machinery
        // count()/list()
        // already use for their own where-filters.
        WherePredicate versionPredicate =
                versioned
                        ? (currentVersion == null
                                ? new WherePredicate.IsNull(VERSION_ATTRIBUTE_NAME)
                                : new WherePredicate.Comparison(
                                        VERSION_ATTRIBUTE_NAME, WherePredicate.Operator.EQ, 0))
                        : null;
        ResolvedWhere versionWhere =
                currentVersion != null
                        ? new ResolvedWhere(versionPredicate, List.of(currentVersion))
                        : null;

        // UPDATE only ever re-stamps updated_at — created_at is never rewritten here, so no
        // override is ever supplied for it: bindSlots() falls through to the ordinary per-attribute
        // access.attributeValue(entity, "created_at") path (when the dialect's UPDATE SET clause
        // happens
        // to include that column, since it is an ordinary TableMeta.attributes() entry),
        // round-tripping
        // whatever the entity already carries — never a fresh stamp.
        boolean stampsUpdatedAt = hasUpdatedAtColumn(meta);
        Instant updatedAtOverride =
                stampsUpdatedAt ? Instant.now().truncatedTo(ChronoUnit.MICROS) : null;

        // UPDATE never binds or rewrites external_id (Table#externalId's own
        // immutable-after-INSERT contract) — unlike created_at/updated_at, which stay ordinary
        // TableMeta.attributes() entries at UPDATE (round-tripped unchanged, or re-stamped), the
        // external_id column is excluded from the SET clause entirely: the dialect never even sees
        // it for
        // this call, so no BindSlot.Attribute("external_id") is ever emitted here, and no override
        // mechanism is needed on the UPDATE side at all (bindSlots() below is passed
        // externalIdOverride =
        // null unconditionally).
        TableMeta updateMeta = hasExternalIdColumn(meta) ? withoutExternalIdColumn(meta) : meta;
        DmlStatement statement =
                dialect.updateSql(physicalTableName(meta), updateMeta, versionPredicate);
        Long versionOverride = versioned ? newVersion : null;

        Supplier<Integer> updateAction =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                entity,
                                                access,
                                                id,
                                                null,
                                                versionWhere,
                                                versionOverride,
                                                null,
                                                updatedAtOverride,
                                                null);
                                        return ps.executeUpdate();
                                    }
                                }),
                                "the ConnectionCallback for update()'s UPDATE always returns an int, never null");
        int affected = timed(OPERATION_UPDATE, meta, updateAction);
        if (affected == 0) {
            // Zero rows under the (optional) version predicate means someone else's write already
            // changed — or deleted — this row since it was last synchronised; the same exception
            // also correctly covers a never-synchronised, hand-assembled entity (the "never-
            // synchronised fail-fast" scenario): its fabricated id/version pair matches no real
            // row, so
            // this affected-rows check catches it exactly the same way, with no separate mechanism
            // needed.
            throw new KekropOptimisticLockException(entityClass, id);
        }
        if (versioned) {
            // Write-back only after the UPDATE is confirmed to have affected a row — same placement
            // discipline as insert()'s own writeId()/writeVersion() calls above.
            access.writeVersion(entity, newVersion);
        }
        if (updatedAtOverride != null) {
            // Same "write back only after confirmed success" placement as writeVersion above
            // — created_at is deliberately never written back here (no fresh stamp was ever bound
            // for it
            // on this path).
            access.writeUpdatedAt(entity, updatedAtOverride);
        }
        // Snapshot refresh point 3/3: a successful UPDATE only — the throw above returns
        // before this line on a failed statement, leaving the previous snapshot untouched by
        // construction.
        access.refreshSnapshot(entity);
    }

    /**
     * The bound on the upsert's internal retries when its INSERT loses a race against a concurrent insert
     * of the same key: the loop re-reads the (by then committed) row and takes the update path, so one
     * retry is the normal outcome and a second is already rare. Exhausting this fails the call rather than
     * looping, which only repeated insert-then-delete churn on the same key can cause.
     */
    static final int UPSERT_MAX_ATTEMPTS = 3;

    /** What one upsert statement did: {@code row} is {@code null} when it wrote nothing. */
    private record UpsertOutcome<E extends KekropEntity>(@Nullable E row, boolean inserted) {}

    /** What the locking shape did: the entity as written, and whether this call inserted it. */
    private record LockedOutcome<E extends KekropEntity>(@NotNull E written, boolean inserted) {}

    /**
     * {@code upsert(candidate).onConflict(...).ignore()}: inserts {@code candidate} unless a row with its
     * key exists. Package-private: its one caller is {@link UpsertOnConflict}, which has validated the key.
     *
     * @param entityClass the entity type
     * @param candidate   the not-yet-persisted candidate
     * @param keyColumns  the validated conflict key's physical columns
     * @return {@code true} if inserted, {@code false} if the key already existed
     */
    <E extends KekropEntity> boolean upsertIgnore(
            @NotNull Class<E> entityClass,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns) {
        return upsert(entityClass, candidate, keyColumns, false);
    }

    /**
     * {@code upsert(candidate).onConflict(...).replace()}: inserts {@code candidate} unless a row with its
     * key exists, otherwise overwrites that row's user attributes with the candidate's. Same caller as
     * {@link #upsertIgnore}.
     *
     * @return {@code candidate}, filled with the written row's id and framework columns
     */
    <E extends KekropEntity> @NotNull E upsertReplace(
            @NotNull Class<E> entityClass,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns) {
        upsert(entityClass, candidate, keyColumns, true);
        return candidate;
    }

    /**
     * {@code upsert(candidate).onConflict(...).update(change)}: inserts {@code candidate} unless a row with
     * its key exists; otherwise locks that row, runs {@code change} on it and writes the result. Always the
     * locked shape, whatever hooks the entity declares (DATABASE-CORE-UPSERT-4): {@code change} may only run
     * on a row this call has locked. Same caller as {@link #upsertIgnore}.
     *
     * @return the filled candidate after an insert, otherwise the existing row's entity as changed and written
     */
    <E extends KekropEntity> @NotNull E upsertUpdate(
            @NotNull Class<E> entityClass,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            @NotNull Consumer<E> change) {
        Objects.requireNonNull(change, "change");
        requireNotPersistedCandidate(entityClass, candidate);
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);
        checkBytesLengths(entityClass, meta, candidate, access);
        return lockedUpsertInTransaction(
                        entityClass, meta, access, candidate, keyColumns, false, change)
                .written();
    }

    private static <E extends KekropEntity> void requireNotPersistedCandidate(
            @NotNull Class<E> entityClass, @NotNull E candidate) {
        if (candidate.id() != null) {
            throw new KekropDatabaseException(
                    "upsert(...) needs a candidate that is not persisted, but this '"
                            + entityClass.getName()
                            + "' already has id() "
                            + candidate.id()
                            + " (a candidate is filled by its first "
                            + "ignore()/replace()/update() call and cannot be upserted again).");
        }
    }

    private <E extends KekropEntity> @NotNull LockedOutcome<E> lockedUpsertInTransaction(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite,
            @Nullable Consumer<E> change) {
        Supplier<LockedOutcome<E>> work =
                () ->
                        upsertLocking(
                                entityClass,
                                meta,
                                access,
                                candidate,
                                keyColumns,
                                overwrite,
                                change);
        if (transactionContext.isTransactionBound()) {
            return Objects.requireNonNull(work.get());
        }
        return Objects.requireNonNull(
                transactionContext.transaction(work),
                "the upsert's transaction work always returns an outcome, never null");
    }

    private <E extends KekropEntity> boolean upsert(
            @NotNull Class<E> entityClass,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite) {
        requireNotPersistedCandidate(entityClass, candidate);
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<E> access = EntityRegistry.accessOf(entityClass);
        checkBytesLengths(entityClass, meta, candidate, access);

        // An entity with no hook to order against the existence check needs no lock: one INSERT ...
        // ON
        // CONFLICT statement is atomic by itself. Hooks must run between the check and the write,
        // which
        // takes the row lock and several statements, and those need one transaction.
        // Either hook selects the locked shape for ignore()/replace() (DATABASE-CORE-UPSERT-1/2);
        // update(change)
        // never reaches this method and always takes the locked shape (DATABASE-CORE-UPSERT-4).
        boolean lockShape = access.declaresBeforeInsert() || access.declaresBeforeUpdate();
        if (!lockShape) {
            return upsertSingleStatement(
                    entityClass, meta, access, candidate, keyColumns, overwrite);
        }
        return lockedUpsertInTransaction(
                        entityClass, meta, access, candidate, keyColumns, overwrite, null)
                .inserted();
    }

    private <E extends KekropEntity> boolean upsertSingleStatement(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite) {
        checkNotNullAttributes(entityClass, meta, candidate, access);
        UpsertOutcome<E> outcome = upsertStatement(meta, access, candidate, keyColumns, overwrite);
        E row = outcome.row();
        if (row == null) {
            return false;
        }
        adoptWrittenRow(candidate, row, meta, access);
        access.refreshSnapshot(candidate);
        return outcome.inserted();
    }

    /**
     * The hook-aware shape: lock the row by key, then the update path when it exists, or the insert path
     * ({@code INSERT ... ON CONFLICT DO NOTHING}) when it does not. A lost race (the INSERT wrote nothing
     * because a concurrent transaction inserted the key first) loops back to re-read the row, at most
     * {@link #UPSERT_MAX_ATTEMPTS} times. {@code @BeforeInsert} runs once, before the first INSERT: on a
     * lost race it has already run on a candidate that ends up not inserted (the recorded exception).
     *
     * <p>With a non-null {@code change} the existing-row path runs it on the locked row, exactly once: the
     * branch returns or throws, so no retry can reach a second call.
     */
    private <E extends KekropEntity> @NotNull LockedOutcome<E> upsertLocking(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite,
            @Nullable Consumer<E> change) {
        boolean beforeInsertRan = false;
        for (int attempt = 1; attempt <= UPSERT_MAX_ATTEMPTS; attempt++) {
            E existing = lockExistingRow(meta, access, candidate, keyColumns);
            if (existing != null) {
                if (change != null) {
                    applyChange(entityClass, meta, access, existing, keyColumns, change);
                    updateExistingRow(entityClass, meta, access, existing, existing);
                    return new LockedOutcome<>(existing, false);
                }
                if (overwrite) {
                    updateExistingRow(entityClass, meta, access, candidate, existing);
                }
                return new LockedOutcome<>(candidate, false);
            }
            if (!beforeInsertRan) {
                Long idBeforeHook = candidate.id();
                access.beforeInsert(candidate);
                verifyHookDidNotChangeId(entityClass, idBeforeHook, candidate.id());
                beforeInsertRan = true;
            }
            checkNotNullAttributes(entityClass, meta, candidate, access);
            UpsertOutcome<E> outcome = upsertStatement(meta, access, candidate, keyColumns, false);
            E row = outcome.row();
            if (row != null) {
                adoptWrittenRow(candidate, row, meta, access);
                access.refreshSnapshot(candidate);
                return new LockedOutcome<>(candidate, true);
            }
        }
        throw new KekropDatabaseException(
                "upsert(...) on entity class '"
                        + entityClass.getName()
                        + "' lost the race against concurrent "
                        + "inserts of the same key "
                        + keyColumns
                        + " "
                        + UPSERT_MAX_ATTEMPTS
                        + " times in a "
                        + "row and gave up (the internal retry bound).");
    }

    /**
     * Runs the {@code INSERT ... ON CONFLICT} statement for {@code candidate} with the insert-time framework
     * stamps bound: {@code version = 1}, one shared {@code created_at}/{@code updated_at} instant and a fresh
     * external id, each only when the table carries that column. The stamps of an existing row that is
     * updated instead are ignored by the statement itself, never written. Metered as an {@code insert}.
     */
    private <E extends KekropEntity> @NotNull UpsertOutcome<E> upsertStatement(
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite) {
        Long versionOverride = hasVersionColumn(meta) ? 1L : null;
        boolean stampsCreatedAt = hasCreatedAtColumn(meta);
        boolean stampsUpdatedAt = hasUpdatedAtColumn(meta);
        Instant timestamp =
                stampsCreatedAt || stampsUpdatedAt
                        ? Instant.now().truncatedTo(ChronoUnit.MICROS)
                        : null;
        Instant createdAtOverride = stampsCreatedAt ? timestamp : null;
        Instant updatedAtOverride = stampsUpdatedAt ? timestamp : null;
        String externalIdOverride = hasExternalIdColumn(meta) ? externalIdGenerator.next() : null;

        DmlStatement statement =
                dialect.upsertSql(physicalTableName(meta), meta, keyColumns, overwrite);
        Supplier<UpsertOutcome<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                candidate,
                                                access,
                                                null,
                                                null,
                                                null,
                                                versionOverride,
                                                createdAtOverride,
                                                updatedAtOverride,
                                                externalIdOverride);
                                        try (ResultSet row = ps.executeQuery()) {
                                            if (!row.next()) {
                                                return new UpsertOutcome<E>(null, false);
                                            }
                                            boolean inserted =
                                                    row.getBoolean(
                                                            Dialect.UPSERT_INSERTED_COLUMN_ALIAS);
                                            return new UpsertOutcome<>(
                                                    access.fromRow(row), inserted);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for the upsert statement always returns an outcome, never null");
        return timed(OPERATION_INSERT, meta, action);
    }

    /**
     * Runs {@code change} on the locked {@code existing} row, then rejects a change of the id or of any
     * conflict-key attribute (DATABASE-UPSERT-14, the stance of DATABASE-CORE-HOOKS-4): the key found the
     * row, so a different key would write a row the lock does not cover. Nothing has been written yet when
     * this throws; an exception of {@code change} itself propagates unchanged.
     *
     * <p>The framework columns (version, created_at, updated_at, external_id) are restored to the values as
     * read once {@code change} returns, so the UPDATE and the hook never see a value {@code change} put there
     * (DATABASE-UPSERT-5, DATABASE-UPSERT-11): the version written is always the one read + 1.
     */
    private <E extends KekropEntity> void applyChange(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E existing,
            @NotNull List<@NotNull String> keyColumns,
            @NotNull Consumer<E> change) {
        Long idBefore = existing.id();
        Long versionRead = hasVersionColumn(meta) ? access.versionValue(existing) : null;
        Instant createdAtRead = hasCreatedAtColumn(meta) ? existing.createdAt() : null;
        Instant updatedAtRead = hasUpdatedAtColumn(meta) ? existing.updatedAt() : null;
        String externalIdRead = hasExternalIdColumn(meta) ? existing.externalId() : null;
        List<Object> keyBefore = new ArrayList<>(keyColumns.size());
        for (String column : keyColumns) {
            keyBefore.add(detachedCopy(access.attributeValue(existing, column)));
        }
        change.accept(existing);
        if (versionRead != null) {
            access.writeVersion(existing, versionRead);
        }
        if (createdAtRead != null) {
            access.writeCreatedAt(existing, createdAtRead);
        }
        if (updatedAtRead != null) {
            access.writeUpdatedAt(existing, updatedAtRead);
        }
        if (externalIdRead != null) {
            access.writeExternalId(existing, externalIdRead);
        }
        if (!Objects.equals(idBefore, existing.id())) {
            throw new KekropDatabaseException(
                    "The update(...) change on entity class '"
                            + entityClass.getName()
                            + "' changed id() from "
                            + idBefore
                            + " to "
                            + existing.id()
                            + " — a change must not alter the id; nothing "
                            + "was written.");
        }
        for (int i = 0; i < keyColumns.size(); i++) {
            Object after = access.attributeValue(existing, keyColumns.get(i));
            if (!Objects.deepEquals(keyBefore.get(i), after)) {
                throw new KekropDatabaseException(
                        "The update(...) change on entity class '"
                                + entityClass.getName()
                                + "' changed the "
                                + "onConflict field '"
                                + keyColumns.get(i)
                                + "' from "
                                + describe(keyBefore.get(i))
                                + " to "
                                + describe(after)
                                + " — a change must not alter an onConflict field; "
                                + "nothing was written.");
            }
        }
    }

    /** A byte array is the one mutable attribute value: copy it so an in-place edit by {@code change} shows. */
    private static @Nullable Object detachedCopy(@Nullable Object value) {
        return value instanceof byte[] bytes ? bytes.clone() : value;
    }

    private static @NotNull String describe(@Nullable Object value) {
        // Size only, never the content (DATABASE-CORE-CRUD-21).
        return value instanceof byte[] bytes
                ? "<" + bytes.length + " bytes>"
                : String.valueOf(value);
    }

    /**
     * Reads the row whose key columns equal the candidate's, locking it with {@code FOR UPDATE} for the rest
     * of the transaction, or {@code null} when there is none. A {@code NULL} key value never equals
     * anything (and never conflicts in a unique index), so it short-circuits to "no row".
     */
    private <E extends KekropEntity> @Nullable E lockExistingRow(
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull List<@NotNull String> keyColumns) {
        List<Object> values = new ArrayList<>(keyColumns.size());
        List<WherePredicate> comparisons = new ArrayList<>(keyColumns.size());
        for (String column : keyColumns) {
            Object value = access.attributeValue(candidate, column);
            if (value == null) {
                return null;
            }
            values.add(bindableValueOf(attributeMetaOf(meta, column).type(), value));
            comparisons.add(
                    new WherePredicate.Comparison(
                            column, WherePredicate.Operator.EQ, values.size() - 1));
        }
        WherePredicate predicate =
                comparisons.size() == 1
                        ? comparisons.getFirst()
                        : new WherePredicate.And(comparisons);
        ResolvedWhere where = new ResolvedWhere(predicate, values);
        DmlStatement statement = dialect.lockedSelectSql(physicalTableName(meta), meta, predicate);

        Supplier<Optional<E>> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                null,
                                                null,
                                                null,
                                                null,
                                                where,
                                                null,
                                                null,
                                                null,
                                                null);
                                        try (ResultSet row = ps.executeQuery()) {
                                            if (!row.next()) {
                                                return Optional.<E>empty();
                                            }
                                            E existing = access.fromRow(row);
                                            // Snapshot refresh point 1/3: after a read.
                                            access.refreshSnapshot(existing);
                                            return Optional.of(existing);
                                        }
                                    }
                                }),
                                "the ConnectionCallback for the upsert's locking read always returns an Optional, never null");
        return timed(OPERATION_SELECT, meta, action).orElse(null);
    }

    /**
     * The update path of {@code replace()} on a hooked entity: the candidate takes the existing row's id and
     * framework columns, {@code @BeforeUpdate} runs with the row as read ({@code existing}'s snapshot), then
     * every attribute is written by id. No version predicate: the row is locked by this transaction, so no
     * concurrent write can have changed it since {@link #lockExistingRow} read it.
     */
    private <E extends KekropEntity> void updateExistingRow(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access,
            @NotNull E candidate,
            @NotNull E existing) {
        adoptWrittenRow(candidate, existing, meta, access);
        Long idBeforeHook = candidate.id();
        access.beforeUpdate(candidate, access.snapshot(existing));
        verifyHookDidNotChangeId(entityClass, idBeforeHook, candidate.id());
        checkNotNullAttributes(entityClass, meta, candidate, access);
        Long id =
                Objects.requireNonNull(
                        candidate.id(), "adoptWrittenRow() just wrote the existing row's id");

        boolean versioned = hasVersionColumn(meta);
        Long currentVersion = versioned ? access.versionValue(existing) : null;
        long newVersion = currentVersion == null ? 1L : currentVersion + 1L;
        Long versionOverride = versioned ? newVersion : null;
        Instant updatedAtOverride =
                hasUpdatedAtColumn(meta) ? Instant.now().truncatedTo(ChronoUnit.MICROS) : null;
        // external_id is excluded from the SET clause, exactly as update() does; created_at is
        // rewritten
        // with the value adoptWrittenRow() copied over, i.e. unchanged.
        TableMeta updateMeta = hasExternalIdColumn(meta) ? withoutExternalIdColumn(meta) : meta;
        DmlStatement statement = dialect.updateSql(physicalTableName(meta), updateMeta, null);

        Supplier<Integer> action =
                () ->
                        Objects.requireNonNull(
                                transactionContext.withConnection(connection -> {
                                    try (PreparedStatement ps =
                                            connection.prepareStatement(statement.sql())) {
                                        bindSlots(
                                                connection,
                                                ps,
                                                statement,
                                                meta,
                                                candidate,
                                                access,
                                                id,
                                                null,
                                                null,
                                                versionOverride,
                                                null,
                                                updatedAtOverride,
                                                null);
                                        return ps.executeUpdate();
                                    }
                                }),
                                "the ConnectionCallback for the upsert's UPDATE always returns an int, never null");
        if (timed(OPERATION_UPDATE, meta, action) == 0) {
            throw new KekropDatabaseException(
                    "upsert(...) found the row with id "
                            + id
                            + " of entity class '"
                            + entityClass.getName()
                            + "' by key and locked it, but its UPDATE affected no row.");
        }
        if (versioned) {
            access.writeVersion(candidate, newVersion);
        }
        if (updatedAtOverride != null) {
            access.writeUpdatedAt(candidate, updatedAtOverride);
        }
        // Snapshot refresh point 3/3: a successful UPDATE.
        access.refreshSnapshot(candidate);
    }

    /**
     * Copies the id and every framework-owned column the table carries (version, created_at, updated_at,
     * external_id) from {@code row}, a row as the database holds it, into {@code candidate}.
     */
    private <E extends KekropEntity> void adoptWrittenRow(
            @NotNull E candidate,
            @NotNull E row,
            @NotNull TableMeta meta,
            @NotNull EntityAccess<E> access) {
        access.writeId(candidate, row.requireId());
        if (hasVersionColumn(meta)) {
            Long version = access.versionValue(row);
            if (version != null) {
                access.writeVersion(candidate, version);
            }
        }
        if (hasCreatedAtColumn(meta)) {
            Instant createdAt = row.createdAt();
            if (createdAt != null) {
                access.writeCreatedAt(candidate, createdAt);
            }
        }
        if (hasUpdatedAtColumn(meta)) {
            Instant updatedAt = row.updatedAt();
            if (updatedAt != null) {
                access.writeUpdatedAt(candidate, updatedAt);
            }
        }
        if (hasExternalIdColumn(meta)) {
            String externalId = row.externalId();
            if (externalId != null) {
                access.writeExternalId(candidate, externalId);
            }
        }
    }

    /**
     * Whether {@code meta} carries the implicit, framework-owned {@code "version"} column — the
     * gate {@link #insert}/{@link #update} use to decide whether to apply any optimistic-locking
     * behavior at all. {@code false} for a table without that attribute, which keeps optimistic locking
     * opt-in per table rather than an unconditional assumption about {@link TableMeta#attributes()}'s
     * shape.
     */
    private static boolean hasVersionColumn(@NotNull TableMeta meta) {
        return hasAttribute(meta);
    }

    /**
     * Whether {@code meta} carries the implicit, framework-owned {@code created_at} column
     * — the gate {@link #insert} uses to decide whether to stamp it at all. Decided by {@link
     * AttributeMeta#createdAtColumn()}, the explicit marker —
     * deliberately NOT by attribute name: a user's own attribute can legitimately be named {@code
     * created_at} too (the {@code kekrop-database-e2e} {@code AuditedItem} sample entity does exactly
     * this), and a name match alone cannot tell the two apart. {@code false} for a table whose
     * attributes do not set the marker, same opt-in-per-table shape as {@link #hasVersionColumn}.
     */
    private static boolean hasCreatedAtColumn(@NotNull TableMeta meta) {
        return hasMarkedAttribute(meta, AttributeMeta::createdAtColumn);
    }

    /**
     * Whether {@code meta} carries the implicit, framework-owned {@code updated_at} column
     * — the gate {@link #insert}/{@link #update} use to decide whether to (re-)stamp it at all. Same
     * explicit-marker shape as {@link #hasCreatedAtColumn}, decided by {@link
     * AttributeMeta#updatedAtColumn()}.
     */
    private static boolean hasUpdatedAtColumn(@NotNull TableMeta meta) {
        return hasMarkedAttribute(meta, AttributeMeta::updatedAtColumn);
    }

    /**
     * Whether {@code meta} carries the implicit, framework-owned {@code external_id} column
     * — the gate {@link #insert} uses to decide whether to generate and stamp it at all, and {@link
     * #update} uses to decide whether the column must be excluded from the {@code UPDATE} SET clause
     * entirely (see {@link #withoutExternalIdColumn}). Same explicit-marker shape as {@link
     * #hasCreatedAtColumn}/{@link #hasUpdatedAtColumn}, decided by {@link AttributeMeta#externalIdColumn()}
     * (see that method for why {@code external_id} needs a marker rather than a name match).
     */
    private static boolean hasExternalIdColumn(@NotNull TableMeta meta) {
        return hasMarkedAttribute(meta, AttributeMeta::externalIdColumn);
    }

    /**
     * Rebuilds {@code meta} with its framework-owned {@code external_id} attribute
     * REMOVED from {@link TableMeta#attributes()} — the mechanism {@link #update} uses to keep {@code
     * external_id} out of the {@code UPDATE} SET clause entirely: {@link Dialect#updateSql} builds its
     * SET assignments by looping over exactly {@code table.attributes}, so a {@link TableMeta} that
     * never carries the column in the first place is all a {@link Dialect} implementation needs to leave
     * it untouched — no {@link Dialect} SPI change, no bind-slot override, and every other attribute's
     * position/order in the resulting statement is unaffected. Only ever called when {@link
     * #hasExternalIdColumn} already confirmed the column is present, so it is always found and removed;
     * every other field of {@code meta} (name, schema mode, indexes) is carried through unchanged.
     */
    private static @NotNull TableMeta withoutExternalIdColumn(@NotNull TableMeta meta) {
        List<AttributeMeta> withoutExternalId = new ArrayList<>();
        for (AttributeMeta attribute : meta.attributes()) {
            if (!attribute.externalIdColumn()) {
                withoutExternalId.add(attribute);
            }
        }
        return new TableMeta(meta.name(), meta.schemaMode(), withoutExternalId, meta.indexes());
    }

    // Single caller (hasVersionColumn), single value (VERSION_ATTRIBUTE_NAME) — a private helper
    // with
    // one caller and one value is not a variation point, so the constant is used directly rather
    // than
    // threaded through a parameter (Qodana SameParameterValue).
    private static boolean hasAttribute(@NotNull TableMeta meta) {
        for (AttributeMeta attribute : meta.attributes()) {
            if (VERSION_ATTRIBUTE_NAME.equals(attribute.name())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMarkedAttribute(
            @NotNull TableMeta meta, @NotNull Predicate<AttributeMeta> marker) {
        for (AttributeMeta attribute : meta.attributes()) {
            if (marker.test(attribute)) {
                return true;
            }
        }
        return false;
    }

    private <E extends KekropEntity> void checkNotNullAttributes(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull E entity,
            @NotNull EntityAccess<E> access) {
        for (AttributeMeta attribute : meta.attributes()) {
            // Created_at/updated_at/external_id are framework-owned, NOT NULL in the
            // schema by construction, but never yet populated at this point (CrudExecutor
            // stamps/generates
            // them itself, after this pre-check runs) — never evaluated here, regardless of their
            // own
            // notNull flag. Decided by the explicit marker (which
            // extends the same marker family to external_id — see
            // AttributeMeta#externalIdColumn()'s own
            // Javadoc), never by name: a user's own attribute legitimately named
            // created_at/updated_at
            // (e.g. kekrop-database-e2e's AuditedItem) must still go through this notNull check
            // like any
            // ordinary attribute.
            if (isFrameworkOwnedGeneratedColumn(attribute)) {
                continue;
            }
            if (attribute.notNull() && access.attributeValue(entity, attribute.name()) == null) {
                throw new KekropConstraintViolationException(
                        "Entity class '"
                                + entityClass.getName()
                                + "', attribute '"
                                + attribute.name()
                                + "' is declared @Attribute(notNull = true) but its current value is null.");
            }
        }
        checkBytesLengths(entityClass, meta, entity, access);
    }

    /**
     * The {@code BYTES} size limit ({@code DATABASE-CORE-CRUD-20}): every {@code BYTES} attribute with a
     * declared {@code length} is read and a longer array is refused before any SQL is built. Runs where
     * {@link #checkNotNullAttributes} runs, so after the lifecycle hook; an upsert also runs it on the
     * candidate as given before it opens a transaction or sends a statement, because the candidate travels
     * in the insert SQL even when the row exists. The message carries sizes only, never the content
     * ({@code DATABASE-CORE-CRUD-21}).
     *
     * @param entityClass the entity class, named in the refusal
     * @param meta        the entity's metadata, whose {@code BYTES} attributes are checked
     * @param entity      the entity (or upsert candidate) whose current values are read
     * @param access      the generated accessor used to read each value
     * @throws KekropConstraintViolationException if a {@code BYTES} value is longer than its attribute's
     *                                            declared size limit; the message names the class, the
     *                                            attribute, the limit and the actual size
     */
    private <E extends KekropEntity> void checkBytesLengths(
            @NotNull Class<E> entityClass,
            @NotNull TableMeta meta,
            @NotNull E entity,
            @NotNull EntityAccess<E> access) {
        for (AttributeMeta attribute : meta.attributes()) {
            if (attribute.type() != ColumnType.BYTES || attribute.length() < 0) {
                continue;
            }
            if (access.attributeValue(entity, attribute.name()) instanceof byte[] value
                    && value.length > attribute.length()) {
                throw new KekropConstraintViolationException(
                        "Entity class '"
                                + entityClass.getName()
                                + "', attribute '"
                                + attribute.name()
                                + "' is a BYTES attribute with a size limit of "
                                + attribute.length()
                                + " bytes but its current value is "
                                + value.length
                                + " bytes.");
            }
        }
    }

    private static boolean isFrameworkOwnedGeneratedColumn(@NotNull AttributeMeta attribute) {
        return attribute.createdAtColumn()
                || attribute.updatedAtColumn()
                || attribute.externalIdColumn();
    }

    /**
     * Binds every {@code ?} placeholder in {@code statement.bindSlots} order — the sole bind-order
     * contract (see {@link BindSlot}). {@code connection} is required only when the list contains a
     * {@link BindSlot.WhereArray}, to call {@link Connection#createArrayOf} — every other slot
     * kind binds through {@code ps} alone. {@code entity}/
     * {@code access} are required only when the list contains a {@link BindSlot.Attribute} (otherwise a
     * {@link NullPointerException}; an attribute slot naming an attribute missing from {@code meta} is an
     * {@link IllegalStateException}, see {@link #attributeMetaOf}); {@code id} is
     * required only when it contains a {@link
     * BindSlot.Id} — a {@code null} id there is a {@link Dialect} implementation bug (a statement that
     * legitimately has no id, e.g. {@code count}'s, never emits a {@code BindSlot.Id} in the first
     * place), so it fails fast rather than silently binding {@code WHERE id = NULL}.
     * A {@code null} attribute value binds a typed SQL {@code NULL} via {@link
     * PreparedStatement#setNull}, never the untyped {@link PreparedStatement#setObject(int, Object)}
     * the JDBC spec calls out as non-portable for {@code NULL}. {@code page} is required only when the
     * list contains a {@link BindSlot.Limit}/{@link BindSlot.Offset} — same fail-fast
     * shape as the {@code id} case above, guarding against a {@link Dialect} that emits a paging bind
     * slot on a statement {@link #list} built without a page. {@code where} is required only when the
     * list contains a {@link BindSlot.WhereValue} — same fail-fast shape again, guarding
     * against a {@link Dialect} that emits a where-value bind slot on a statement built without a filter;
     * a {@link BindSlot.WhereValue#index()} out of {@code where.values}' bounds is likewise a
     * {@link Dialect} bug and surfaces as the same {@link IndexOutOfBoundsException} {@code List.get}
     * itself throws — no defensive re-wrapping, since this is exactly the same "trust the caller-facing
     * contract, fail loudly on an implementor bug" stance {@link #attributeMetaOf} already takes.
     * {@code where} is required, the same fail-fast way, when the list contains a {@link
     * BindSlot.WhereArray} too — the array path reads every one of its own {@code valueIndexes}
     * out of the same {@code where.values} list.
     *
     * <p><b>{@code versionOverride}.</b> Required only when the list contains a {@link
     * BindSlot.Attribute} whose name is the implicit {@code "version"} column: bound in place of {@link
     * EntityAccess#attributeValue}'s own (stale) value, since {@link #insert}/{@link #update} bind the
     * NEW version being written (the literal {@code 1}, or {@code current + 1}), never the entity's
     * unmodified field. Every other {@link BindSlot.Attribute} name is unaffected and still reads
     * through {@link EntityAccess#attributeValue}; {@code null} for every caller ({@link #get},
     * {@link #count}, {@link #list}, {@link #delete}) whose statement never contains a {@code "version"}
     * attribute slot at all.
     *
     * <p><b>{@code createdAtOverride}/{@code updatedAtOverride}.</b> Same override mechanism
     * as {@code versionOverride}, one per framework-owned timestamp column: non-{@code null} only when
     * {@link #insert}/{@link #update} are stamping that specific column on this call — {@link #insert}
     * may supply both (the SAME shared {@link Instant}), {@link #update} only ever supplies {@code
     * updatedAtOverride} (never {@code createdAtOverride} — {@code created_at} is never rewritten at
     * UPDATE, so that slot always falls through to the ordinary {@link EntityAccess#attributeValue} read
     * below, round-tripping whatever the entity already carries). {@code null} for every caller ({@link
     * #get}, {@link #count}, {@link #list}, {@link #delete}) whose statement never contains either
     * attribute slot at all.
     *
     * <p><b>{@code externalIdOverride}.</b> Same override mechanism again, for the
     * framework-owned {@code external_id} column: non-{@code null} only on {@link #insert}, the freshly
     * generated UUIDv7 bound in place of {@link EntityAccess#attributeValue}'s own value (there is no
     * user field for it to read in the first place). {@link #update} never supplies this override — its
     * own statement never even contains a {@code BindSlot.Attribute("external_id")} slot to begin with
     * (the column is excluded from the {@code UPDATE} SET clause entirely, {@link
     * #withoutExternalIdColumn}), so this parameter is always {@code null} on that path, exactly like
     * every other caller ({@link #get}, {@link #count}, {@link #list}, {@link #delete}) whose statement
     * never contains this attribute slot at all.
     */
    private <E extends KekropEntity> void bindSlots(
            @NotNull Connection connection,
            @NotNull PreparedStatement ps,
            @NotNull DmlStatement statement,
            @NotNull TableMeta meta,
            @Nullable E entity,
            @Nullable EntityAccess<E> access,
            @Nullable Long id,
            @Nullable PageSpec page,
            @Nullable ResolvedWhere where,
            @Nullable Long versionOverride,
            @Nullable Instant createdAtOverride,
            @Nullable Instant updatedAtOverride,
            @Nullable String externalIdOverride)
            throws SQLException {
        int index = 1;
        // Resolved at most once per statement, on the first WhereValue slot: a per-slot tree walk
        // would be
        // quadratic for a large IN bound as one placeholder per value.
        @Nullable ColumnType[] whereTypes = null;
        for (BindSlot slot : statement.bindSlots()) {
            switch (slot) {
                case BindSlot.Attribute(String name) -> {
                    Objects.requireNonNull(entity, "entity");
                    Objects.requireNonNull(access, "access");
                    ColumnType type = attributeMetaOf(meta, name).type();
                    Object value;
                    if (versionOverride != null && VERSION_ATTRIBUTE_NAME.equals(name)) {
                        value = versionOverride;
                    } else if (createdAtOverride != null
                            && CREATED_AT_ATTRIBUTE_NAME.equals(name)) {
                        value = createdAtOverride;
                    } else if (updatedAtOverride != null
                            && UPDATED_AT_ATTRIBUTE_NAME.equals(name)) {
                        value = updatedAtOverride;
                    } else if (externalIdOverride != null
                            && EXTERNAL_ID_ATTRIBUTE_NAME.equals(name)) {
                        value = externalIdOverride;
                    } else {
                        value = access.attributeValue(entity, name);
                    }
                    if (value == null) {
                        ps.setNull(index, sqlTypeOf(type));
                    } else {
                        // Explicit SQL type + JDBC-native shape conversion — see bindableValueOf()
                        // for why
                        // TIMESTAMP needs it.
                        ps.setObject(index, bindableValueOf(type, value), sqlTypeOf(type));
                    }
                }
                case BindSlot.Id() -> {
                    Objects.requireNonNull(
                            id,
                            "dialect returned a BindSlot.Id for a statement executed "
                                    + "without an id: "
                                    + statement.sql());
                    ps.setObject(index, id);
                }
                case BindSlot.Limit() -> {
                    Objects.requireNonNull(
                            page,
                            "dialect returned a BindSlot.Limit for a statement "
                                    + "executed without a page: "
                                    + statement.sql());
                    ps.setObject(index, (long) page.size());
                }
                case BindSlot.Offset() -> {
                    Objects.requireNonNull(
                            page,
                            "dialect returned a BindSlot.Offset for a statement "
                                    + "executed without a page: "
                                    + statement.sql());
                    ps.setObject(index, page.offset());
                }
                case BindSlot.WhereValue(int valueIndex) -> {
                    Objects.requireNonNull(
                            where,
                            "dialect returned a BindSlot.WhereValue for a statement "
                                    + "executed without a where-filter: "
                                    + statement.sql());
                    Object value = where.values().get(valueIndex);
                    if (whereTypes == null) {
                        whereTypes = whereValueTypesOf(where, meta);
                    }
                    ColumnType type =
                            valueIndex < whereTypes.length ? whereTypes[valueIndex] : null;
                    if (type == null) {
                        throw new IllegalStateException(
                                "Dialect BindSlot.WhereValue("
                                        + valueIndex
                                        + ") is not owned by any comparison "
                                        + "or IN leaf of the resolved where predicate for table '"
                                        + meta.name()
                                        + "'.");
                    }
                    // Same conversion and explicit SQL type an Attribute slot of this type gets: an
                    // untyped
                    // setObject makes PgJDBC refuse a TIMESTAMP's Instant ("Can't infer the SQL
                    // type").
                    ps.setObject(index, bindableValueOf(type, value), sqlTypeOf(type));
                }
                case BindSlot.WhereArray(
                                List<Integer> valueIndexes,
                                ColumnType type,
                                String sqlTypeName) -> {
                    Objects.requireNonNull(
                            where,
                            "dialect returned a BindSlot.WhereArray for a statement "
                                    + "executed without a where-filter: "
                                    + statement.sql());
                    // Same per-element conversion an ordinary BindSlot.Attribute of this type would
                    // get
                    // — reusing bindableValueOf keeps the array path's element shapes identical to
                    // the scalar path's, rather than a second, independently-maintained conversion
                    // table.
                    Object[] elements = new Object[valueIndexes.size()];
                    for (int i = 0; i < valueIndexes.size(); i++) {
                        elements[i] =
                                bindableValueOf(type, where.values().get(valueIndexes.get(i)));
                    }
                    Array sqlArray = connection.createArrayOf(sqlTypeName, elements);
                    ps.setArray(index, sqlArray);
                }
            }
            index++;
        }
    }

    /**
     * The invocation-contract id-change fail-fast: a lifecycle hook ({@code @BeforeInsert},
     * {@code @BeforeUpdate} or {@code @BeforeDelete}) must not change {@link KekropEntity#id}. The id is
     * captured immediately before the hook runs and compared against the id read immediately after — a
     * mismatch fails fast, naming the entity class and both id values, rather than letting a misbehaving
     * hook silently corrupt which row the current operation targets.
     */
    private static void verifyHookDidNotChangeId(
            @NotNull Class<?> entityClass,
            @Nullable Long idBeforeHook,
            @Nullable Long idAfterHook) {
        if (!Objects.equals(idBeforeHook, idAfterHook)) {
            throw new KekropDatabaseException(
                    "A lifecycle hook on entity class '"
                            + entityClass.getName()
                            + "' changed id() from "
                            + idBeforeHook
                            + " to "
                            + idAfterHook
                            + " — a hook must not change the entity's "
                            + "id.");
        }
    }

    /**
     * The {@link ColumnType} of every where-value, indexed like {@link ResolvedWhere#values()}, resolved in
     * ONE walk of the predicate tree: each {@code Comparison} leaf names its physical column (the {@code id}
     * column is always {@code LONG}, any other column is an attribute of {@code meta}) and each {@code IN}
     * leaf carries its type itself, so no second per-slot type channel is needed and the where path reuses
     * {@link #bindableValueOf}/{@link #sqlTypeOf} instead of its own conversion table. An entry stays
     * {@code null} when no leaf owns that index.
     */
    private static @Nullable ColumnType @NotNull [] whereValueTypesOf(
            @NotNull ResolvedWhere where, @NotNull TableMeta meta) {
        @Nullable ColumnType[] types = new ColumnType[where.values().size()];
        collectWhereValueTypes(where.predicate(), meta, types);
        return types;
    }

    private static void collectWhereValueTypes(
            @NotNull WherePredicate predicate,
            @NotNull TableMeta meta,
            @Nullable ColumnType @NotNull [] types) {
        switch (predicate) {
            case WherePredicate.Comparison c -> {
                if (c.valueIndex() >= 0 && c.valueIndex() < types.length) {
                    types[c.valueIndex()] =
                            BindSlot.Id.COLUMN_NAME.equals(c.column())
                                    ? ColumnType.LONG
                                    : attributeMetaOf(meta, c.column()).type();
                }
            }
            case WherePredicate.In in -> {
                for (int valueIndex : in.valueIndexes()) {
                    if (valueIndex >= 0 && valueIndex < types.length) {
                        types[valueIndex] = in.type();
                    }
                }
            }
            // JSONB leaves: the json text binds as JSONB, every key, path element and path-compared
            // value as
            // TEXT; the key and path lists reach the dialect as text[] arrays, converted per
            // element.
            case WherePredicate.Contains c ->
                    typeWhereValue(types, ColumnType.JSONB, c.valueIndex());
            case WherePredicate.ContainedBy c ->
                    typeWhereValue(types, ColumnType.JSONB, c.valueIndex());
            case WherePredicate.HasKey c -> typeWhereValue(types, ColumnType.TEXT, c.valueIndex());
            case WherePredicate.HasAnyKey c -> typeWhereTextValues(types, c.keyIndexes());
            case WherePredicate.HasAllKeys c -> typeWhereTextValues(types, c.keyIndexes());
            case WherePredicate.PathComparison c -> {
                typeWhereTextValues(types, c.pathIndexes());
                typeWhereValue(types, ColumnType.TEXT, c.valueIndex());
            }
            case WherePredicate.PathIn c -> {
                typeWhereTextValues(types, c.pathIndexes());
                typeWhereTextValues(types, c.valueIndexes());
            }
            case WherePredicate.PathIsNull c -> typeWhereTextValues(types, c.pathIndexes());
            case WherePredicate.PathIsNotNull c -> typeWhereTextValues(types, c.pathIndexes());
            case WherePredicate.And and ->
                    and.operands().forEach(o -> collectWhereValueTypes(o, meta, types));
            case WherePredicate.Or or ->
                    or.operands().forEach(o -> collectWhereValueTypes(o, meta, types));
            case WherePredicate.Not not -> collectWhereValueTypes(not.operand(), meta, types);
            case WherePredicate.All ignored -> {}
            case WherePredicate.None ignored -> {}
            case WherePredicate.IsNull ignored -> {}
            case WherePredicate.IsNotNull ignored -> {}
        }
    }

    private static void typeWhereValue(
            @Nullable ColumnType @NotNull [] types, @NotNull ColumnType type, int valueIndex) {
        if (valueIndex >= 0 && valueIndex < types.length) {
            types[valueIndex] = type;
        }
    }

    /** Types every listed value slot as {@code TEXT}: the key, path and path-compared value binds. */
    private static void typeWhereTextValues(
            @Nullable ColumnType @NotNull [] types, @NotNull List<@NotNull Integer> valueIndexes) {
        for (int valueIndex : valueIndexes) {
            typeWhereValue(types, ColumnType.TEXT, valueIndex);
        }
    }

    private static @NotNull AttributeMeta attributeMetaOf(
            @NotNull TableMeta meta, @NotNull String name) {
        for (AttributeMeta attribute : meta.attributes()) {
            if (attribute.name().equals(name)) {
                return attribute;
            }
        }
        throw new IllegalStateException(
                "Dialect BindSlot.Attribute references unknown attribute '"
                        + name
                        + "' — not present in "
                        + "TableMeta.attributes() for table '"
                        + meta.name()
                        + "'.");
    }

    /**
     * The closed {@link ColumnType} → {@code java.sql.Types} mapping used to bind a typed {@code NULL}
     * — exhaustive over {@link ColumnType} with no {@code default}, so adding a new
     * logical type without extending this mapping is a compile error, not a silent gap. {@code JSONB} maps
     * to {@link Types#OTHER}, which makes the driver hand the text to the server for it to resolve to
     * {@code jsonb} ({@code DATABASE-CORE-CRUD-10}); {@code UUID} maps to {@link Types#OTHER} as well, for
     * the server to resolve to {@code uuid} (the value itself is still bound as a {@link java.util.UUID},
     * never as text).
     *
     * @param type the column's logical type
     * @return the {@code java.sql.Types} code
     */
    private static int sqlTypeOf(@NotNull ColumnType type) {
        return switch (type) {
            case STRING -> Types.VARCHAR;
            case TEXT -> Types.LONGVARCHAR;
            case INT -> Types.INTEGER;
            case LONG -> Types.BIGINT;
            case BOOL -> Types.BOOLEAN;
            case DECIMAL -> Types.DECIMAL;
            case TIMESTAMP -> Types.TIMESTAMP;
            case DATE -> Types.DATE;
            // ENUM renders as varchar, byte-for-byte like STRING.
            case ENUM -> Types.VARCHAR;
            // PgJDBC binds OTHER as an untyped-by-name object the server resolves to jsonb.
            case JSONB -> Types.OTHER;
            // Same OTHER hint as JSONB: the driver hands a typed null to the server to resolve as
            // uuid.
            case UUID -> Types.OTHER;
            // bytea binds as a binary value: the byte[] reaches the driver as itself, never as
            // text.
            case BYTES -> Types.BINARY;
        };
    }

    /**
     * The closed {@link ColumnType} → JDBC-bindable-value mapping applied to every non-{@code null} bind
     * — the write-side mirror of {@link JdbcValues}' read-side driver-native shapes, same
     * "exhaustive over {@link ColumnType}, no {@code default}" shape as {@link #sqlTypeOf}. Only {@code
     * TIMESTAMP} needs an actual conversion: the model carries it as {@link Instant}, but PgJDBC accepts
     * no JSR-310 type for {@code TIMESTAMP}/{@code timestamptz} bind values except {@link
     * java.time.OffsetDateTime} — an unconverted {@link Instant} makes the driver fall back to
     * string-converting it, then reject its own ISO-8601 {@code Z}-suffixed representation as an
     * unparsable timestamp. {@link Timestamp} is the shape {@link JdbcValues#instant} already accepts
     * back on read, so converting to it here keeps the two directions symmetric. Every other logical
     * type's Java shape is already one PgJDBC binds natively ({@link java.util.UUID} included, so a {@code
     * UUID} value is never rendered to text), so it passes through unchanged. Both this
     * conversion and the explicit SQL-type hint {@link #bindSlots} passes alongside it are required for a
     * correct bind against PgJDBC.
     *
     * <p><b>{@code ENUM}.</b> The model carries it as an {@link Enum}, but the column
     * is physically {@code varchar} — converted to the stored {@link Enum#name()}
     * form here, never {@link Enum#ordinal()} (an ordinal breaks silently the moment a constant is
     * inserted anywhere but at the end). A value that is not an {@link Enum} at all (a contract
     * violation upstream — {@code accepts(Class)} should already have rejected it) passes through
     * unchanged rather than fail here a second time.
     */
    private static @NotNull Object bindableValueOf(
            @NotNull ColumnType type, @NotNull Object value) {
        return switch (type) {
            case TIMESTAMP -> value instanceof Instant instant ? Timestamp.from(instant) : value;
            case ENUM -> value instanceof Enum<?> enumValue ? enumValue.name() : value;
            case STRING, TEXT, INT, LONG, BOOL, DECIMAL, DATE, JSONB, UUID, BYTES -> value;
        };
    }

    private @NotNull String physicalTableName(@NotNull TableMeta meta) {
        return tableNamePrefix + meta.name();
    }

    @SuppressWarnings("unchecked")
    private <E extends KekropEntity> @NotNull Class<E> classOf(@NotNull E entity) {
        return (Class<E>) entity.getClass();
    }
}
