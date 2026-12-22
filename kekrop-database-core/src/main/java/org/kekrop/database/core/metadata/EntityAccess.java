package org.kekrop.database.core.metadata;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * The per-entity access seam ({@code DATABASE-CORE-ACCESS-1}): both directions
 * {@code CrudExecutor} needs into a hand-written or (later) handler-generated entity class, since the
 * runtime never reads {@code @Attribute} reflectively (retention {@code CLASS}) and {@link
 * AttributeMeta} carries no Java field name to reflect against even if it did.
 *
 * <p><b>Write side — {@link #attributeValue}.</b> Extracts one attribute's current value off an entity
 * instance, addressed by {@link AttributeMeta#name()} (the logical/column name, never a Java field
 * name) — what {@code CrudExecutor} binds into an INSERT/UPDATE.
 *
 * <p><b>Read side — {@link #fromRow} and {@link #writeId}.</b> {@link #fromRow} materializes a
 * brand-new entity instance from one {@link ResultSet} row, including the framework-owned surrogate id
 * — the read half select-by-id and raw-lane {@code queryAs} both use. {@link
 * #writeId} instead writes a newly DB-assigned id into an <em>existing</em> entity instance after an
 * INSERT ({@code getGeneratedKeys}), since that path already holds the caller's own object and must
 * not silently replace it with a fresh one.
 *
 * <p><b>Registered alongside {@link TableMeta}</b> in {@link EntityRegistry} ({@link
 * EntityRegistry#registerAccess}/{@link EntityRegistry#accessOf}) — a hand-written implementation in
 * tests, a handler-generated implementation with full private-member access at the
 * bytecode level in production, matching {@code KekropEntity#id}'s "no setter" contract.
 *
 * @param <T> the entity type this access seam serves
 */
public interface EntityAccess<T extends KekropEntity> {

    /**
     * The current value of the attribute named {@code attributeName} on {@code entity}.
     *
     * @param entity        the entity instance to read from
     * @param attributeName the logical attribute/column name (see {@link AttributeMeta#name()}), never
     *                      a Java field name
     * @return the attribute's current value, or {@code null} if it is currently unset
     */
    @Nullable
    Object attributeValue(@NotNull T entity, @NotNull String attributeName);

    /**
     * Writes a newly DB-assigned id into {@code entity} in place, after an INSERT obtained it via
     * {@code getGeneratedKeys()} — the entity instance itself is never replaced.
     *
     * @param entity the entity instance to update
     * @param id     the DB-assigned surrogate id
     */
    void writeId(@NotNull T entity, long id);

    /**
     * The current value of this entity's framework-owned, implicit optimistic-locking {@code version}
     * counter — {@code null} for a row that predates the column's introduction, or for an
     * entity never yet synchronised with the database. {@code CrudExecutor.update} reads this to bind
     * the {@code UPDATE ... WHERE id = ? AND version = ?} (or {@code AND version IS NULL}) conflict
     * check.
     *
     * <p>Abstract, with no no-op default, so an implementor cannot silently opt out of optimistic
     * locking ({@code DATABASE-CORE-ACCESS-4}); {@link #writeId} has the same shape.
     *
     * @param entity the entity instance to read from
     * @return the current version, or {@code null} if none is known
     */
    @Nullable
    Long versionValue(@NotNull T entity);

    /**
     * Writes the new version stamped by a successful INSERT/UPDATE into {@code entity} in place —
     * the write accessor {@code CrudExecutor} calls strictly after that write is confirmed to have
     * affected a row, never before (same "write only after confirmed success" discipline as {@link
     * #writeId}). Abstract for the same reason as {@link #versionValue}.
     *
     * @param entity  the entity instance to update
     * @param version the new version, as just persisted
     */
    void writeVersion(@NotNull T entity, long version);

    /**
     * Writes the row's creation instant, stamped by a successful INSERT, into {@code entity} in place
     * — the write accessor {@code CrudExecutor} calls strictly after that INSERT is
     * confirmed to have affected a row, never before (same "write only after confirmed success"
     * discipline as {@link #writeId}/{@link #writeVersion}). Called only when the entity's table carries
     * the implicit {@code created_at} column (i.e. {@code @Table(createdAt = true)}); never called at
     * UPDATE — {@code created_at} is stamped once, at INSERT, and is never rewritten afterward.
     *
     * <p>A {@code default} no-op, unlike {@link #versionValue}/{@link #writeVersion}: the column is a
     * per-table opt-in, so an implementor for a table without it needs no override ({@code
     * DATABASE-CORE-ACCESS-5}).
     *
     * @param entity    the entity instance to update
     * @param createdAt the row's creation instant, as just persisted (already truncated to microseconds)
     */
    default void writeCreatedAt(@NotNull T entity, @NotNull Instant createdAt) {
        // Intentionally empty: a no-op default, see the method Javadoc.
    }

    /**
     * Writes the row's last-write instant, stamped by a successful INSERT or UPDATE, into {@code entity}
     * in place — the write accessor {@code CrudExecutor} calls strictly after that write is
     * confirmed to have affected a row, never before (same discipline as {@link #writeId}/{@link
     * #writeVersion}/{@link #writeCreatedAt}). Called at both INSERT and UPDATE, whenever the entity's
     * table carries the implicit {@code updated_at} column (i.e. {@code @Table(updatedAt = true)}),
     * always with a freshly stamped instant — {@code save} always issues a full-row UPDATE, so no
     * attribute-level diffing decides whether to re-stamp it.
     *
     * <p>A {@code default} no-op, for the reason given at {@link #writeCreatedAt}.
     *
     * @param entity    the entity instance to update
     * @param updatedAt the row's last-write instant, as just persisted (already truncated to
     *                  microseconds)
     */
    default void writeUpdatedAt(@NotNull T entity, @NotNull Instant updatedAt) {
        // Intentionally empty: a no-op default, see the method Javadoc.
    }

    /**
     * Writes the row's framework-owned opaque public id, generated once by a successful INSERT, into
     * {@code entity} in place — the write accessor {@code CrudExecutor} calls strictly
     * after that INSERT is confirmed to have affected a row, never before (same "write only after
     * confirmed success" discipline as {@link #writeId}/{@link #writeVersion}/{@link #writeCreatedAt}).
     * Called only when the entity's table carries the implicit {@code external_id} column (i.e. {@code
     * @Table(externalId = true)}); never called at UPDATE — the value is generated once, at INSERT, and
     * is immutable afterwards ({@code Table#externalId}'s contract, unlike {@link #writeUpdatedAt}'s
     * every-write re-stamping).
     *
     * <p>A {@code default} no-op, for the reason given at {@link #writeCreatedAt}.
     *
     * @param entity     the entity instance to update
     * @param externalId the entity's external id, as just generated and persisted (the canonical 36-char
     *                   lowercase hyphenated string)
     */
    default void writeExternalId(@NotNull T entity, @NotNull String externalId) {
        // Intentionally empty: a no-op default, see the method Javadoc.
    }

    /**
     * Materializes a brand-new entity instance from the current row of {@code row}, including the
     * framework-owned surrogate id — the read side used by select-by-id and the raw lane's
     * {@code queryAs}.
     *
     * <p><b>Implementations MUST read columns by name, never by position</b> ({@code
     * DATABASE-CORE-ACCESS-3}): e.g. {@code row.getObject("id")}, never {@code row.getObject(1)}.
     * {@code queryAs} feeds a caller's own {@code SELECT} result, whose column order the framework does
     * not control, into this method.
     *
     * @param row a positioned {@link ResultSet} whose current row holds this entity's columns
     * @return a fully-hydrated entity instance
     * @throws SQLException on any JDBC failure reading {@code row}, including a column named here that is
     *                       absent from {@code row} (the shape {@code queryAs} translates into its own
     *                       "queryAs requires the full entity row" addressed exception)
     */
    @NotNull
    T fromRow(@NotNull ResultSet row) throws SQLException;

    /**
     * Runs this entity's {@code @BeforeInsert} lifecycle hook, if one was declared and
     * generated for this entity class — called by {@code CrudExecutor} on the insert branch of {@code
     * save}, strictly before its {@code notNull} pre-check, so a hook can fill a {@code notNull}
     * attribute before that check would otherwise reject it.
     *
     * <p><b>Transaction.</b> The hook runs on the caller's thread and never opens a transaction of its
     * own: inside the caller's {@code db.transaction(...)}, when one is bound, it shares that
     * transaction with the write; otherwise it runs outside any transaction and a write the hook performs
     * is not atomic with the insert ({@code DATABASE-CORE-HOOKS-7}). The same holds for {@link
     * #beforeUpdate} and {@link #beforeDelete}.
     *
     * <p><b>No-op default</b> ({@code DATABASE-CORE-HOOKS-1}): an entity declaring no
     * {@code @BeforeInsert} pays nothing.
     *
     * @param entity the entity about to be inserted (its {@link org.kekrop.database.KekropEntity#id id}
     *               is {@code null}: this is the insert branch of {@code save})
     */
    default void beforeInsert(@NotNull T entity) {
        // Intentionally empty: the no-hook case for an entity with no @BeforeInsert declaration.
    }

    /**
     * Runs this entity's {@code @BeforeUpdate} lifecycle hook, if one was declared and
     * generated for this entity class, passing it {@code snapshot} as the hook's own single parameter —
     * same placement (before the {@code notNull} pre-check; transaction as in {@link #beforeInsert}) and no-op
     * default as {@link #beforeInsert}.
     *
     * @param entity   the entity about to be updated — the new state about to be written
     * @param snapshot this entity's state as of the last synchronisation with the database (see {@link
     *                 #snapshot}), or {@code null} if none has been captured yet
     */
    default void beforeUpdate(@NotNull T entity, @Nullable T snapshot) {
        // Intentionally empty: the no-hook case for an entity with no @BeforeUpdate declaration.
    }

    /**
     * Runs this entity's {@code @BeforeDelete} lifecycle hook, if one was declared and
     * generated for this entity class — called by {@code CrudExecutor} before the delete; transaction
     * as in {@link #beforeInsert}. Same no-op default as {@link #beforeInsert}.
     *
     * @param entity the entity about to be deleted
     */
    default void beforeDelete(@NotNull T entity) {
        // Intentionally empty: the no-hook case for an entity with no @BeforeDelete declaration.
    }

    /**
     * This entity's snapshot: its state as of the last synchronisation with the database (the last read,
     * or the last successful insert/update) — never "what is in the row right now". A concurrent writer
     * having changed the row in the meantime is a separate concern (optimistic locking), not
     * this seam's.
     *
     * <p>No-op default: an entity declaring no {@code @BeforeUpdate} carries no snapshot at all and
     * always answers {@code null} here. An implementation that carries one produces it in its
     * {@link #refreshSnapshot} override.
     *
     * @param entity the entity to read the snapshot of
     * @return the last-synchronized snapshot, or {@code null} if none has been captured yet (including,
     *         always, for an entity with no {@code @BeforeUpdate})
     */
    default @Nullable T snapshot(@NotNull T entity) {
        return null;
    }

    /**
     * Refreshes {@code entity}'s own snapshot (see {@link #snapshot}) to its current state. Called at
     * exactly three points — after a read (by {@code CrudExecutor}'s {@code get}/{@code list}/{@code fetchPage} and, the
     * same way, by {@code RawExecutor}'s {@code queryAs}), after a successful INSERT (by {@code
     * CrudExecutor}), after a successful UPDATE (by {@code CrudExecutor}) — unconditionally,
     * with no branch of its own checking whether the entity declares {@code @BeforeUpdate}: the no-op
     * default here is what makes that unconditional call free for an entity that does not. A failed
     * statement never reaches this call, so the previous snapshot is left untouched by construction, not
     * by a check.
     *
     * @param entity the entity whose snapshot to refresh
     */
    default void refreshSnapshot(@NotNull T entity) {
        // Intentionally empty: the no-hook case for an entity with no @BeforeUpdate declaration.
    }

    /**
     * Whether the entity declares a {@code @BeforeInsert} hook. Read only by the upsert path, which uses
     * it to choose between a single {@code INSERT ... ON CONFLICT} statement (no hook to order against the
     * existence check) and the lock-then-write shape (hooks must run between the check and the write).
     *
     * <p>The default is {@code true}, the safe answer: an implementation that does not say otherwise gets
     * the lock-then-write shape, which runs every hook. An implementation whose entity declares no
     * {@code @BeforeInsert} may return {@code false} to unlock the single-statement shape.
     *
     * @return {@code true} if a {@code @BeforeInsert} hook may exist
     */
    default boolean declaresBeforeInsert() {
        return true;
    }

    /**
     * Whether the entity declares a {@code @BeforeUpdate} hook; the counterpart of {@link
     * #declaresBeforeInsert()} with the same safe default.
     *
     * @return {@code true} if a {@code @BeforeUpdate} hook may exist
     */
    default boolean declaresBeforeUpdate() {
        return true;
    }

    /**
     * Whether the entity declares a {@code @BeforeDelete} hook; same safe default as {@link
     * #declaresBeforeInsert()}. Read by the delete paths that may skip the hook-aware shape for an entity
     * with no hook. The handler-generated access overrides all three (DATABASE-HANDLER-HOOK-11).
     *
     * @return {@code true} if a {@code @BeforeDelete} hook may exist
     */
    default boolean declaresBeforeDelete() {
        return true;
    }
}
