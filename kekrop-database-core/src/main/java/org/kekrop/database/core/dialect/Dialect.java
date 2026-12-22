package org.kekrop.database.core.dialect;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.core.schema.SchemaReconciler;

/**
 * The database-dialect SPI seam ({@code DATABASE-CORE-DIALECT-1}): the vendor-owned
 * counterpart that keeps {@code kekrop-database-core} {@code if(postgres)}-free.
 *
 * <p>Growth: {@code DATABASE-CORE-DIALECT-2}.
 *
 * <p><b>Implementation contract</b> ({@code DATABASE-CORE-DIALECT-3}): an implementation MUST be
 * stateless, thread-safe and equipped with a public no-arg constructor (required for {@link
 * java.util.ServiceLoader} discovery via {@link DialectResolver}).
 *
 * <p>DML methods: {@code DATABASE-CORE-DIALECT-11}.
 *
 * <p>The surrogate id column name: {@code DATABASE-CORE-DIALECT-14}.
 *
 * <p>Reconciliation and change-log methods: {@code DATABASE-CORE-DIALECT-23}.
 *
 * <p>Paged read: {@code DATABASE-CORE-DIALECT-21}.
 *
 * <p>Where-filter parameter: {@code DATABASE-CORE-DIALECT-20}.
 *
 * <p>Server major-version guard: {@code DATABASE-CORE-DIALECT-24}.
 *
 * <p>Paged read with total: {@code DATABASE-CORE-QUERY-7}.
 *
 * <p>Change-log declarative rendering: {@code DATABASE-CORE-DECLARATIVE-8}.
 */
public interface Dialect {

    /**
     * The reserved result-column alias {@link #pagedSelectWithTotalSql} MUST report its {@code COUNT(*)
     * OVER} window total under — {@code CrudExecutor} reads it back by this exact name, never
     * positionally, the same discipline as {@link BindSlot.Id#COLUMN_NAME} for the generated-key column.
     * Chosen to be unlikely to collide with a real selected column ({@code kekrop}-prefixed, snake_case,
     * like this SPI's other framework-reserved names). Unlike {@code "id"}/{@code "version"}/{@code
     * "created_at"}, this alias is NOT enforced as a reserved {@code @Attribute} name by {@code
     * kekrop-database-handler}'s build-time validation: an entity attribute named identically would
     * collide in the returned {@link java.sql.ResultSet}.
     */
    @NotNull String COUNT_TOTAL_COLUMN_ALIAS = "kekrop_count_total";

    /**
     * The dialect's selection key: a lowercase, stable identifier (e.g. {@code "postgres"}). This is
     * also the value users write in configuration to select this dialect explicitly — see {@link
     * DialectResolver#resolve(String)}.
     *
     * @return the lowercase selection key, never {@code null}
     */
    @NotNull
    String name();

    /**
     * The server major version this dialect implementation is built and tested against.
     * {@code KekropDatabase}'s shared open path compares this value against
     * {@code Connection.getMetaData.getDatabaseMajorVersion} on the very connection it already
     * borrows for schema reconciliation, before reconciliation itself runs: a mismatch fails {@code
     * open(...)} fast with a {@link org.kekrop.database.KekropDatabaseException} naming both the
     * expected and the found major version, rather than letting a version-specific behavioral
     * difference surface later as an unexplained failure. Only the major version is constrained here —
     * the exact patch level is each deployment's own business ({@code DATABASE-CORE-DIALECT-24}).
     * This method is abstract, with no default body and no sentinel opt-out ({@code
     * DATABASE-CORE-OPEN-4}).
     *
     * @return the server major version this implementation was built and tested against — every
     *         implementor declares one, with no opt-out (see the class Javadoc)
     */
    int supportedServerMajorVersion();

    /**
     * The {@code INSERT} statement for one row of {@code table}, binding every user attribute (never
     * the id — it is DB-assigned; the executor obtains it via {@code getGeneratedKeys} afterward, no
     * dialect-specific {@code RETURNING} syntax).
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @return the {@code INSERT} statement and its bind-slot list
     */
    @NotNull
    DmlStatement insertSql(@NotNull String physicalTableName, @NotNull TableMeta table);

    /**
     * The full-row {@code UPDATE ... WHERE id = ?} statement for {@code table}: every user attribute is
     * rewritten, addressed by the surrogate id ({@code save} never does a partial
     * update).
     *
     * <p><b>{@code versionPredicate}.</b> {@code null} renders {@code WHERE id = ?} alone. Non-{@code
     * null} is {@code CrudExecutor}'s optimistic-locking conflict check — an {@code AND}-ed extension of
     * the same {@code WHERE} clause, rendered the way {@link #countSql}/{@link #pagedSelectSql} render
     * their {@code @Nullable} {@link WherePredicate}: an exhaustive {@code switch} over {@link
     * WherePredicate}, emitting one {@link BindSlot.WhereValue} per rendered {@code ?} — always after the
     * {@link BindSlot.Id} entry this method emits, since the predicate renders after {@code id = ?} in
     * the SQL text. {@code CrudExecutor} supplies either a {@link WherePredicate.Comparison} (a known
     * current version — one bind value, index {@code 0}) or a {@link WherePredicate.IsNull} (a {@code
     * NULL} current version — no bind value).
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @param versionPredicate   the optimistic-locking version predicate to {@code AND} onto the {@code
     *                           WHERE} clause, or {@code null} for {@code WHERE id = ?} alone
     * @return the {@code UPDATE} statement and its bind-slot list
     */
    @NotNull
    DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate);

    /**
     * The {@code SELECT ... WHERE id = ?} statement for {@code table}, used by {@code get(id)}.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @return the {@code SELECT ... WHERE id = ?} statement and its bind-slot list
     */
    @NotNull
    DmlStatement selectByIdSql(@NotNull String physicalTableName, @NotNull TableMeta table);

    /**
     * The {@code SELECT COUNT(*)} statement for {@code table}, used by {@code count}.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @param where              the resolved where-filter to render as a {@code WHERE} clause,
     * or {@code null} for no filter at all (the whole table's count)
     * @return the {@code SELECT COUNT(*)} statement and its bind-slot list
     */
    @NotNull
    DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where);

    /**
     * The {@code DELETE ... WHERE id = ?} statement for {@code table}.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @return the {@code DELETE ... WHERE id = ?} statement and its bind-slot list
     */
    @NotNull
    DmlStatement deleteSql(@NotNull String physicalTableName, @NotNull TableMeta table);

    /**
     * {@code DELETE FROM table WHERE <where>}: deletes every row the resolved predicate matches in one
     * statement ({@code DATABASE-POSTGRES-DML-13}). The bind slots are the predicate's own, in render order,
     * with no {@link BindSlot.Id}. It must be run as an update; its count is the number of rows deleted.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @param where              the resolved predicate to render as the {@code WHERE} clause
     * @return the statement and its bind slots
     */
    @NotNull
    DmlStatement deleteWhereSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where);

    /**
     * Reads every table under {@code tableNamePrefix} in the connected database and returns its neutral
     * shape: a whole-database read, not one call per table. Every attribute's
     * physical type is already reverse-mapped to {@link org.kekrop.database.ColumnType} — a physical
     * type with no logical mapping is reported instead via {@link ActualTable#unmappableColumns()},
     * never thrown from here. Executes its own reads on {@code connection}; the implementation contract
     * (stateless, thread-safe) is unchanged — {@code connection} carries all the call's state.
     *
     * <p><b>Identifier casing.</b> {@link SchemaReconciler}'s diff compares
     * every identifier (table and column name) case-insensitively, {@code Locale.ROOT}. An
     * implementation is therefore free to report table/column names in whatever casing the database
     * itself hands back — including a vendor's own case-folding of unquoted identifiers (e.g.
     * PostgreSQL lower-cases them) — with no normalization step of its own required for the diff to
     * converge.
     *
     * @param connection      the connection to read the schema on
     * @param tableNamePrefix the configured table-name prefix; only tables whose physical name starts
     *                        with it are reported
     * @return every matching table's actual shape, in no particular order; empty if none match
     * @throws SQLException on any underlying JDBC failure; {@link SchemaReconciler} wraps it into an
     *                       addressed {@code KekropDatabaseException}
     */
    @NotNull
    List<@NotNull ActualTable> introspect(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException;

    /**
     * Renders one neutral {@link SchemaOperation} into one or more SQL statements.
     * The sealed {@link SchemaOperation} hierarchy makes an implementation's {@code switch} over it
     * exhaustive: a new operation kind is a compile error here, not a silent gap (accepted in-lockstep
     * growth).
     *
     * @param operation the operation to render
     * @return the SQL statement(s) to execute, in order; never {@code null}, may be empty if {@code
     *         operation} needs no actual DDL under this dialect
     */
    @NotNull
    List<@NotNull String> ddl(@NotNull SchemaOperation operation);

    /**
     * Renders the idempotent prerequisite statements that make {@link
     * org.kekrop.database.GinOperatorClass#TRGM_OPS trigram} indexes available
     * ({@code DATABASE-CORE-DIALECT-29}). {@link SchemaReconciler} runs them ahead of the plan whenever a
     * {@code MANAGED} table declares such an index ({@code DATABASE-CORE-RECONCILE-25}); they are not a
     * {@link SchemaOperation}, and no dialect renders a statement that reverses them
     * ({@code DATABASE-CORE-RECONCILE-26}).
     *
     * <p><b>A default, unlike the abstract methods above.</b> Trigram support is optional for a dialect, so
     * the default throws instead of forcing every implementation to declare it; a model with a trigram
     * index then fails at reconciliation rather than silently skipping the prerequisite.
     *
     * @return the statements, in execution order; never {@code null}
     * @throws UnsupportedOperationException when the dialect does not override this method, i.e. has no
     *                                       trigram index support
     */
    default @NotNull List<@NotNull String> trigramSupportDdl() {
        throw new UnsupportedOperationException(
                getClass().getName() + " has no support for the TRGM_OPS index operator class");
    }

    /**
     * Whether the connected database has a collation named {@code collation}
     * ({@code DATABASE-CORE-COLLATION-3}). The answer comes from the database itself, never from a list
     * kept in the framework ({@code DATABASE-POSTGRES-COLLATION-3}).
     *
     * <p><b>A default, like {@link #trigramSupportDdl}.</b> Collations are optional for a dialect; the
     * default throws, so a model declaring one fails at open instead of skipping the check.
     *
     * @param connection the connection to ask on; never {@code null}
     * @param collation  the declared collation name; never {@code null}
     * @return {@code true} if the database has the collation
     * @throws SQLException                  if the catalog query fails
     * @throws UnsupportedOperationException when the dialect does not override this method
     */
    default boolean collationExists(@NotNull Connection connection, @NotNull String collation)
            throws SQLException {
        throw new UnsupportedOperationException(
                getClass().getName() + " has no support for a declared column collation");
    }

    /**
     * Renders one {@link SchemaOperation.BackfillGeneratedExternalId} operation into SQL text:
     * {@link SchemaReconciler}'s execution loop reaches this THROUGH {@link #ddl}: every
     * implementation's {@code ddl(...)} switch case for {@link
     * SchemaOperation.BackfillGeneratedExternalId} simply delegates here, so there is no second dispatch
     * path a caller has to know about.
     *
     * <p><b>A plain abstract method with no opt-out, like {@link #supportedServerMajorVersion}.</b> An
     * implementation whose {@code ddl(...)} is a single unconditional fallback for every operation kind
     * would compile unchanged against a new sealed case, silently never rendering the per-row generated
     * value ({@code DATABASE-CORE-OPEN-4} describes the same failure mode for the version guard). A
     * separate abstract method has no such escape: every {@code Dialect} implementation must declare a
     * real override to compile at all, whether or not its {@code ddl(...)} calls it.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param column             the desired column's full shape — the framework-owned {@code
     *                           external_id} column ({@link AttributeMeta#externalIdColumn()})
     * @return the SQL statement(s) to execute, in order; never {@code null}
     */
    @NotNull
    List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column);

    /**
     * Renders one {@link SchemaOperation.BackfillGeneratedTimestamp} operation into SQL text:
     * {@link SchemaReconciler}'s execution loop reaches this THROUGH {@link #ddl}: every
     * implementation's {@code ddl(...)} switch case for {@link
     * SchemaOperation.BackfillGeneratedTimestamp} delegates here, the same routing as {@link
     * #externalIdBackfillDdl}.
     *
     * <p><b>A plain abstract method with no opt-out</b>, for the reason {@link #externalIdBackfillDdl}
     * documents: an implementation must declare a real override to compile.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param column             the desired column's full shape — the framework-owned {@code
     *                           created_at} or {@code updated_at} column ({@link
     *                           AttributeMeta#createdAtColumn()}/{@link AttributeMeta#updatedAtColumn()})
     * @return the SQL statement(s) to execute, in order; never {@code null}
     */
    @NotNull
    List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column);

    /**
     * The paged, sorted {@code SELECT * FROM table ORDER BY ... [LIMIT ? OFFSET ?]} statement for the
     * read chain's terminal {@code fetch}. {@code sortKeys} is already fully resolved —
     * every entry's {@link SortKey#column()} is a validated physical column name (a user attribute's
     * column, or the framework-owned surrogate id column, {@link BindSlot.Id#COLUMN_NAME}) — and never
     * empty: core always appends an {@code id} sort key when the caller did not explicitly sort by it,
     * so every call this method ever sees has at least one key (determinism rule). Identifier
     * text (table/column names) cannot be {@code ?}-bound, so {@code sortKeys} is rendered directly into
     * the SQL text — the same trust boundary as {@code physicalTableName}/{@code TableMeta.name}
     * elsewhere in this SPI: every column name here traces back to build-time-baked
     * metadata, never end-user input.
     *
     * <p><b>{@code paged}.</b> When {@code false}, the returned statement has no {@code LIMIT}/{@code
     * OFFSET} clause and {@link DmlStatement#bindSlots()} contains no {@link BindSlot.Limit}/{@link
     * BindSlot.Offset} entries — {@code fetch} without a prior {@code page(...)} call is the whole
     * (sorted) table. When {@code true}, the statement's bind slots MUST include exactly one {@link
     * BindSlot.Limit} and one {@link BindSlot.Offset} (in whatever order this dialect's syntax needs —
     * {@code CrudExecutor} walks {@link DmlStatement#bindSlots()} verbatim, the same "no implicit
     * convention" contract as every other DML method here); the actual numeric values travel as bind
     * values supplied by the caller at execution time, never baked into the SQL text.
     *
     * <p>NULLs sort last: {@code DATABASE-CORE-QUERY-13}.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @param sortKeys           the resolved {@code ORDER BY} keys, in priority order; never empty
     * @param paged              whether the statement must include a {@code LIMIT}/{@code OFFSET} clause
     * @param where              the resolved where-filter to render as a {@code WHERE} clause,
     * or {@code null} for no filter at all
     * @return the paged {@code SELECT} statement and its bind-slot list
     */
    @NotNull
    DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where);

    /**
     * The paged, sorted, total-carrying {@code SELECT ..., COUNT(*) OVER AS} {@link
     * #COUNT_TOTAL_COLUMN_ALIAS} {@code FROM table ... ORDER BY ... LIMIT ? OFFSET ?} statement for
     * {@code KekropQuery.fetchPage} — the rows of one page and the total row count
     * matching the SAME {@code where} restriction, together in ONE statement, so the two can never
     * disagree with each other the way two separate queries legitimately could under a concurrent write
     * between them.
     *
     * <p><b>Always paged</b> — unlike {@link #pagedSelectSql}, whose {@code paged} flag may be {@code
     * false}, this method exists only for {@code fetchPage(...)}, which always restricts to one page: the
     * returned statement's {@link DmlStatement#bindSlots()} always contains exactly one {@link
     * BindSlot.Limit} and one {@link BindSlot.Offset}, mirroring {@link #pagedSelectSql}'s own {@code
     * paged = true} shape, in whatever order this dialect's syntax needs.
     *
     * <p>The window total: {@code DATABASE-CORE-QUERY-7}.
     *
     * <p>{@code NULLS LAST} and every other rendering rule ({@code sortKeys} never empty, the {@code
     * where}/{@code sortKeys} rendering order, identifier trust boundary) are those of {@link
     * #pagedSelectSql}.
     *
     * @param physicalTableName the already-prefixed physical table name
     * @param table              the entity's resolved table metadata
     * @param sortKeys           the resolved {@code ORDER BY} keys, in priority order; never empty
     * @param where              the resolved where-filter to render as a {@code WHERE} clause, or {@code
     *                           null} for no filter at all
     * @return the paged, total-carrying {@code SELECT} statement and its bind-slot list
     */
    @NotNull
    DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where);

    /**
     * Acquires the change-log database-level lock ({@code DATABASE-CORE-RUNNER-3}), keyed on {@code
     * databaseName + tableNamePrefix} so two applications sharing one physical database under different
     * registry names or prefixes never contend on the same lock. Blocks until acquired — the mechanism
     * that makes two concurrent {@code open(...)} calls apply every entry exactly once. {@link
     * ChangeLogRunner#apply} always pairs this with a matching {@link #unlockChangeLog}, explicitly,
     * never relying on {@code connection} being closed to release a session-scoped lock (a pooled
     * connection's {@code close()} keeps the physical session, so the lock would stay held and deadlock
     * later opens; {@code DATABASE-CORE-RUNNER-4}).
     *
     * @param connection      the connection to acquire the lock on
     * @param databaseName    {@link org.kekrop.database.core.config.KekropDatabaseConfig#name()} —
     *                        the registry name this database opens under
     * @param tableNamePrefix the configured table-name prefix
     * @throws SQLException on any underlying JDBC failure
     */
    void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException;

    /**
     * Releases the lock {@link #lockChangeLog} acquired, on the same {@code connection}.
     *
     * @param connection      the connection the lock was acquired on
     * @param databaseName    the same value passed to the matching {@link #lockChangeLog} call
     * @param tableNamePrefix the same value passed to the matching {@link #lockChangeLog} call
     * @throws SQLException on any underlying JDBC failure
     */
    void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException;

    /**
     * Creates the change-log history table under {@code tableNamePrefix} if it does not already exist.
     * Idempotent — safe to call on every
     * {@code open(...)}. Its physical name (also the value the caller must pass as an always-known name
     * to {@link org.kekrop.database.core.schema.SchemaReconciler#reconcile(Dialect, Connection,
     * org.kekrop.database.core.config.KekropDatabaseConfig, java.util.Set)} so it is never mistaken for
     * an orphan) is {@code tableNamePrefix + "schema_history"}.
     *
     * @param connection      the connection to create the table on
     * @param tableNamePrefix the configured table-name prefix, applied to the history table's own
     *                        physical name exactly like every model table's
     * @throws SQLException on any underlying JDBC failure
     */
    void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException;

    /**
     * Every change-log id (a release id or an entry id — the history table shares one id-space between
     * the two granularities, see {@link org.kekrop.database.core.changelog.ChangeLogRunner}) already
     * recorded as applied in the history table. Must be called only after
     * {@link #ensureChangeLogHistoryTable} has run on the same connection.
     *
     * @param connection      the connection to read the history table on
     * @param tableNamePrefix the configured table-name prefix, addressing the same history table {@link
     *                        #ensureChangeLogHistoryTable} created
     * @return every already-applied id's own row, in no particular order; empty if none
     * @throws SQLException on any underlying JDBC failure
     */
    @NotNull
    List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException;

    /**
     * Records one release or entry id as applied — {@link ChangeLogRunner} calls this in the SAME
     * transaction as the corresponding entry's {@link
     * org.kekrop.database.core.changelog.ChangeLogEntry#apply} for an entry-granularity row, or as a
     * plain follow-up statement once every one of a release's entries has succeeded, for a
     * release-granularity row (see {@link ChangeLogRunner}).
     *
     * @param connection      the connection to write the history row on
     * @param tableNamePrefix the configured table-name prefix, addressing the same history table {@link
     *                        #ensureChangeLogHistoryTable} created
     * @param id              the applied release's or entry's own id
     * @param checksum        the applied release's or entry's own checksum
     * @param baseline        {@code true} when this row was recorded by the empty-database baseline path
     *                        (nothing was actually run, the schema was built straight from
     *                        the model), {@code false} for an ordinarily-applied row
     * @throws SQLException on any underlying JDBC failure
     */
    void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline)
            throws SQLException;

    /**
     * Renders one neutral {@link ChangeLogOperation} into one or more SQL statements
     * — the change-log sibling of {@link #ddl}. The sealed {@link ChangeLogOperation}
     * hierarchy makes an implementation's {@code switch} over it exhaustive: a new operation kind is a
     * compile error here, not a silent gap (the same accepted in-lockstep growth {@link #ddl} already
     * relies on). {@link org.kekrop.database.core.changelog.ChangeLogEntry.Declarative#apply} is the one
     * caller, executing every returned statement, in order, inside its own entry transaction.
     *
     * @param operation the operation to render
     * @return the SQL statement(s) to execute, in order; never {@code null}
     */
    @NotNull
    List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation);

    /**
     * The reserved result-column alias {@link #upsertSql} MUST report with {@code true} when its
     * statement inserted the row and {@code false} when it updated an existing one. Only meaningful when
     * {@code overwrite} was {@code true}; a do-nothing statement returns a row exactly when it inserted.
     */
    @NotNull String UPSERT_INSERTED_COLUMN_ALIAS = "kekrop_inserted";

    /**
     * The single-statement upsert for an entity with no hook to order against the existence check:
     * {@code INSERT} of one row with every column in {@code table.attributes} bound as a {@link
     * BindSlot.Attribute} (same slots, in column order, as {@link #insertSql}), {@code ON CONFLICT} on
     * {@code keyColumns}, then either do nothing ({@code overwrite = false}) or overwrite every user
     * attribute from the proposed row, increment {@code version} when the table has that column and take
     * {@code updated_at} from the proposed row; {@code id}, {@code external_id} and {@code created_at} of
     * an existing row are never touched. The statement returns the written row (all columns, so the
     * caller can read the framework columns) plus the {@link #UPSERT_INSERTED_COLUMN_ALIAS} column, and
     * returns no row when {@code overwrite = false} and the key already existed. It must be run as a
     * query.
     *
     * @param physicalTableName the physical table name (prefix included)
     * @param table             the entity's table metadata
     * @param keyColumns        the conflict key's physical columns, at least one
     * @param overwrite         {@code true} for {@code DO UPDATE}, {@code false} for {@code DO NOTHING}
     * @return the statement and its bind slots
     * @throws org.kekrop.database.KekropDatabaseException if {@code keyColumns} is empty: an implementation
     *         rejects it rather than render an {@code ON CONFLICT} with no target
     */
    @NotNull
    DmlStatement upsertSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite);

    /**
     * {@code SELECT * FROM table WHERE <where> FOR UPDATE}: reads the matching rows and locks them for the
     * rest of the enclosing transaction, the existence check of the hook-aware upsert shape.
     *
     * @param physicalTableName the physical table name (prefix included)
     * @param table             the entity's table metadata
     * @param where             the key predicate
     * @return the statement and its bind slots
     */
    @NotNull
    DmlStatement lockedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where);

    /**
     * {@code SELECT * FROM table WHERE <where> ORDER BY id LIMIT <limit> FOR UPDATE}: reads at most {@code
     * limit} of the matching rows, ordered by id, and locks exactly the rows it returns for the rest of the
     * enclosing transaction ({@code DATABASE-CORE-DIALECT-28}). The limit is written into the statement text,
     * never set on the JDBC statement, so the bound holds whatever the driver or an intermediary does. The
     * bind slots are the predicate's own, in render order.
     *
     * @param physicalTableName the physical table name (prefix included)
     * @param table             the entity's table metadata
     * @param where             the resolved predicate
     * @param limit             the most rows to return and lock, at least 1
     * @return the statement and its bind slots
     * @throws org.kekrop.database.KekropDatabaseException if {@code limit} is below 1
     */
    @NotNull
    DmlStatement lockedBatchSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where,
            int limit);
}
