package org.kekrop.database;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * The second step of an upsert: the conflict key is fixed and validated, and the call chooses what
 * happens when a row with that key already exists. The terminals run in the caller's transaction, or
 * open their own when there is none, and are all-or-nothing. A unique violation on the conflict key never
 * reaches the caller and never aborts the caller's transaction; a lost race against a concurrent insert
 * of the same key is retried inside the framework a bounded number of times.
 *
 * <p>The lifecycle hooks always run, per path: {@code @BeforeInsert} on the candidate before an insert,
 * {@code @BeforeUpdate} (with the row as read as the snapshot) before the update of {@link #replace()}, and
 * after {@code change} in {@link #update}. The one exception: when a concurrent insert of the same key lands
 * between the existence check and this call's own INSERT, {@code @BeforeInsert} has already run on a
 * candidate that ends up not inserted, and the call proceeds on the update path.
 *
 * <p>The framework columns are never taken from the caller on the update path: an insert stamps {@code
 * version = 1}, {@code created_at}, {@code updated_at} and {@code external_id} as {@code save()} does; an
 * update increments {@code version}, sets {@code updated_at}, and leaves {@code id}, {@code external_id}
 * and {@code created_at} untouched.
 *
 * @param <T> the entity type being upserted
 */
public interface KekropUpsertOnConflict<T extends KekropEntity> {

    /**
     * Inserts the candidate if no row with its key exists, and does nothing otherwise.
     *
     * @return {@code true} if the candidate was inserted (its id and framework columns are filled exactly
     *         as {@code save()} fills them on insert); {@code false} if a row with the key already
     *         existed, in which case nothing was changed
     * @throws KekropDatabaseException if a hook fails, the bounded internal retries are exhausted, or on
     *                                 any underlying JDBC failure
     */
    boolean ignore();

    /**
     * Inserts the candidate if no row with its key exists; otherwise overwrites every user attribute of
     * the existing row with the candidate's values.
     *
     * @return the entity as written: the filled candidate on insert; on update the candidate carrying the
     *         existing row's own id, {@code external_id} and {@code created_at} (and the new {@code
     *         version}/{@code updated_at}) alongside its attribute values
     * @throws KekropDatabaseException if a hook fails, the bounded internal retries are exhausted, or on
     *                                 any underlying JDBC failure
     */
    @NotNull
    T replace();

    /**
     * Inserts the candidate if no row with its key exists; otherwise reads and locks the existing row
     * ({@code SELECT ... FOR UPDATE}), runs {@code change} on it as an entity and writes the result.
     * The change is plain Java over the existing entity (its own setters): there is no expression language
     * and no atomic single-statement increment.
     *
     * <p>{@code change} is not called on the insert path, runs at most once per call, and only on a row
     * this call has locked, even when the call first loses an insert race and moves to the existing-row
     * path. It must not alter the id or any {@code onConflict} field: either fails the call with {@link
     * KekropDatabaseException} and nothing is written. A {@code change} that throws propagates its exception
     * and nothing is written. On the existing-row path {@code @BeforeUpdate} runs after {@code change}, its
     * snapshot being the row as read.
     *
     * @param change the modification of the existing row; never called on the insert path
     * @return the entity as written: the filled candidate on insert; on update the existing row's entity as
     *         changed (its new {@code version}/{@code updated_at} filled in)
     * @throws KekropDatabaseException if {@code change} alters the id or an {@code onConflict} field, a hook
     *                                 fails, the bounded internal retries are exhausted, or on any
     *                                 underlying JDBC failure
     */
    @NotNull
    T update(@NotNull Consumer<T> change);
}
