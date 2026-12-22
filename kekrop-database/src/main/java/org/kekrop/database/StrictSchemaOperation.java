package org.kekrop.database;

import org.jetbrains.annotations.NotNull;

/**
 * Framework-internal machinery — not part of the application-facing contract a {@code @Table} entity
 * author or a {@code KekropDatabaseConfig} caller ever touches directly.
 * <p>
 * The neutral, dialect-free, JDBC-free shape {@link StrictSchemaClassifier} classifies as additive/
 * destructive per "Strict classification" ({@code
 * DATABASE-STRICT-1}) — the SHARED representation
 * both call sites map their own richer operation type onto, so the classification and its suggestion-text
 * formatter are never forked between them (own requirement):
 * <ul>
 *   <li>{@code kekrop-database-core}'s runtime {@code SchemaReconciler}, enforcing
 *       {@code database.schema-changes=strict} at every {@code KekropDatabase.open(...)};</li>
 *   <li>{@code kekrop-database-handler}'s build-time forgotten-entry oracle, which computes
 *       "parent release snapshot(s) + change-log entries → expected schema" and diffs it against the
 *       current model, with no database and no live connection at all.</li>
 * </ul>
 * <p>
 * Deliberately narrower than the runtime {@code org.kekrop.database.core.schema.SchemaOperation} it
 * mirrors — {@code kekrop-database-handler} may not compile-depend on {@code kekrop-database-core} ({@code DATABASE-STRICT-1}), and this type lives in {@code kekrop-database}, the
 * light api module both sides already compile-depend on. Every field here is exactly what {@link
 * StrictSchemaClassifier} actually reads: a table/column name, and the one boolean ({@link
 * AddColumn#notNull}) its classification actually branches on — never a full column shape, a
 * {@code Dialect}, or a live connection.
 * <p>
 * <b>No longer literally one-for-one with {@code SchemaOperation}.</b> These thirteen
 * members mirrored {@code SchemaOperation}'s own sealed hierarchy one-for-one until {@code
 * SchemaReconciler#toStrictOperation} started mapping a FOURTEENTH {@code SchemaOperation} kind,
 * {@code SchemaOperation.BackfillGeneratedTimestamp} (the {@code created_at}/{@code updated_at} backfill,,
 * onto the existing {@link BackfillGeneratedExternalId} member below rather than growing a
 * fourteenth member here — see that member's own Javadoc for why the reuse is sound. {@code
 * SchemaReconciler}'s own conversion from {@code SchemaOperation} stays an exhaustive, compile-checked
 * switch regardless (a future {@code SchemaOperation} kind is still a compile error at that conversion
 * site, never a silent pass-through) — exhaustiveness over the SOURCE hierarchy is preserved; it is only
 * the member COUNT on this, the TARGET hierarchy, that is no longer equal. Full record: {@code
 * DATABASE-STRICT-1}.
 */
public sealed interface StrictSchemaOperation {

    /** Creates a table that does not yet exist — never destructive. */
    record CreateTable(@NotNull String table) implements StrictSchemaOperation {}

    /**
     * Adds a column to an already-existing table. Destructive exactly when {@code notNull} is {@code true}
     * and it is not the re-add half of a type-mismatch drop+recreate pair (that pairing check is
     * {@link StrictSchemaClassifier}'s own — this record carries no pairing information itself).
     */
    record AddColumn(@NotNull String table, @NotNull String column, boolean notNull)
            implements StrictSchemaOperation {}

    /** Drops a column — always destructive. */
    record DropColumn(@NotNull String table, @NotNull String column)
            implements StrictSchemaOperation {}

    /**
     * Widens/narrows a column's length/precision/scale and/or changes its declared collation — never
     * destructive.
     */
    record AlterColumnLength(@NotNull String table) implements StrictSchemaOperation {}

    /** Relaxes or sets a column's {@code NOT NULL} — never destructive ('s "set NOT NULL" allowance). */
    record AlterColumnNotNull(@NotNull String table) implements StrictSchemaOperation {}

    /** Framework-owned seeding-triple backfill — never destructive (never emitted outside that triple). */
    record BackfillColumn(@NotNull String table) implements StrictSchemaOperation {}

    /**
     * The strict marker for TWO distinct {@code SchemaOperation} kinds, never only the one its name names
     * — {@code SchemaReconciler#toStrictOperation} maps BOTH onto this SAME record:
     * <ul>
     *   <li>{@code SchemaOperation.BackfillGeneratedExternalId} — the framework-owned {@code external_id}
     *       per-row backfill;</li>
     *   <li>{@code SchemaOperation.BackfillGeneratedTimestamp} — the framework-owned {@code created_at}/
     *       {@code updated_at} backfill, added later and deliberately NOT given a fourteenth
     *       member of its own here.</li>
     * </ul>
     * <p>
     * Both are never destructive for the identical reason (each is only ever emitted as the middle step of
     * its own {@code AddColumn} (rendered nullable) → backfill → {@code SetNotNull} seeding triple, on a
     * column already forced nullable by that same triple's first step) — and that "framework-owned,
     * dialect-rendered, never-destructive-and-never-emitted-outside-its-own-seeding-triple" property is the
     * ONLY thing {@link StrictSchemaClassifier#isDestructive} ever reads off this record; it never inspects
     * which of the two source kinds actually produced a given instance. Growing a distinct
     * {@code kekrop-database} member per source kind would therefore touch a third module (this one) to
     * express a distinction {@code StrictSchemaClassifier} does not observe and {@code kekrop-database}
     * itself has no other use for — a deliberate reuse ({@code
     * DATABASE-STRICT-1}), not an oversight or a naming shortcut. A
     * future {@code StrictSchemaOperation} consumer that genuinely needs to tell the two apart would add the
     * missing member then, as its own explicit change, never silently.
     */
    record BackfillGeneratedExternalId(@NotNull String table) implements StrictSchemaOperation {}

    /** The seeding triples' fixed, always-tightening final step — never destructive. */
    record SetNotNull(@NotNull String table) implements StrictSchemaOperation {}

    /** Creates an index — never destructive (carries no data). */
    record CreateIndex(@NotNull String table) implements StrictSchemaOperation {}

    /** Drops an index (including the drop half of a changed-index drop+recreate) — never destructive. */
    record DropIndex(@NotNull String table) implements StrictSchemaOperation {}

    /** Adds a foreign key — never destructive (carries no data). */
    record AddForeignKey(@NotNull String table) implements StrictSchemaOperation {}

    /** Drops a foreign key (including the drop half of a changed-FK drop+recreate) — never destructive. */
    record DropForeignKey(@NotNull String table) implements StrictSchemaOperation {}

    /** Drops a table — always destructive. */
    record DropTable(@NotNull String table) implements StrictSchemaOperation {}
}
