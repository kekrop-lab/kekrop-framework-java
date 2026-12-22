package org.kekrop.database;

import org.jetbrains.annotations.NotNull;

/**
 * The first step of an upsert, started by {@link KekropTableController#upsert}: an immutable step that
 * holds the candidate entity and has exactly one continuation, {@link #onConflict}. The terminals
 * ({@link KekropUpsertOnConflict#ignore()}, {@link KekropUpsertOnConflict#replace()}, {@link
 * KekropUpsertOnConflict#update}) are reachable only after {@code onConflict}, so an upsert without a
 * conflict key cannot be written.
 *
 * <p>Like {@link KekropQuery}, every step returns a NEW object; this one never mutates.
 *
 * @param <T> the entity type being upserted
 */
public interface KekropUpsert<T extends KekropEntity> {

    /**
     * Names the conflict key: the entity fields (the same names {@code where(...)}/{@code sortedBy(...)}
     * take) whose columns must equal, as a set, the columns of one declared {@code @Index(unique = true)}
     * of the entity with an empty {@code where} — a partial unique index is not accepted, because
     * {@code ON CONFLICT} cannot infer it without repeating its predicate.
     *
     * @param fields the key's field names, at least one
     * @return the step that offers the terminals
     * @throws KekropDatabaseException if a field is unknown, or the fields do not match one eligible
     *                                 unique index; the message names the entity's eligible unique indexes
     */
    @NotNull
    KekropUpsertOnConflict<T> onConflict(@NotNull String @NotNull ... fields);
}
