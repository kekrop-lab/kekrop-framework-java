package org.kekrop.database;

import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The static-shaped lookup surface for one entity type ({@code
 * DATABASE-CONTROLLER-1}): {@code get(id)}-style queries cannot be expressed through
 * {@link KekropEntity} itself (there is no instance to dispatch on), so they are served by a
 * controller object obtained separately — via the database object (e.g. {@code
 * db.table(User.class)}) or the static registry entry point recorded for the core slices below.
 *
 * <p>Implemented by hand-written core Java (never handler-generated against this interface), so the
 * single type parameter is safe here — it never runs into the engine's generic-signature
 * restrictions that rule out generics on {@link KekropEntity} itself.
 *
 * <p><b>Naming.</b> {@code KekropTableController} mirrors the feature's own name
 * (database-controller); the {@code Kekrop} prefix disambiguates this type from REST controllers.
 *
 * <p><b>The paged read path starts here.</b> This interface extends {@link KekropQuery},
 * so {@code sortedBy}/{@code page}/{@code where}/{@code fetch}/{@code count}/{@code fetchPage} are directly available
 * on the controller itself — the first step of the immutable listing chain. See {@link KekropQuery}
 * for the chain's full contract. {@code count} is inherited from {@link KekropQuery}, so a
 * {@code where(...)}-filtered chain can also be counted and the unfiltered {@code db.table(X).count}
 * shape is untouched.
 *
 * @param <T> the entity type this controller looks up, bounded by {@link KekropEntity}
 */
public interface KekropTableController<T extends KekropEntity> extends KekropQuery<T> {

    /**
     * Looks up the entity with the given id. Empty means "not found" — a normal lookup outcome, not
     * an exception ({@code DATABASE-CONTROLLER-4}); {@link Optional#orElseThrow()} gives opt-in
     * throwing at the call site.
     *
     * @param id the entity's surrogate id
     * @return the entity, or {@link Optional#empty()} if no row with this id exists
     */
    @NotNull
    Optional<T> get(long id);

    /**
     * Looks up the entity whose framework-owned {@link Table#externalId external id} equals {@code
     * externalId} — the counterpart of {@link #get(long)} for the opaque public id.
     * Empty means "not found", the same normal-outcome contract as {@link #get(long)}.
     *
     * <p><b>Flag-off contract.</b> Calling this on a table
     * whose {@link Table#externalId} flag is not set fails fast with a {@link KekropDatabaseException}
     * naming the entity class — never an empty {@link Optional}, which would hide a misconfiguration
     * behind the ordinary "not found" outcome.
     *
     * <p><b>{@code default}, not abstract — deliberately additive.</b> This
     * interface is implemented by hand-written core Java, never handler-generated ({@link
     * KekropTableController}'s own class-level documentation) — {@code
     * org.kekrop.database.core.crud.TableController} in {@code kekrop-database-core} is the one real
     * production implementor, and this module holds declarations only. The body below is not the
     * contract described above: it only keeps an implementor that does not override this method
     * compiling, and is never reached in production because {@code TableController} overrides it.
     *
     * @param externalId the entity's external id, the canonical 36-char lowercase hyphenated string
     * @return the entity, or {@link Optional#empty} if no row with this external id exists
     * @throws KekropDatabaseException      if this entity's table does not have the {@link
     *                                      Table#externalId} flag set — thrown by a real override such
     *                                      as {@code TableController}, never by the default below,
     *                                      which has no table to check a flag against
     * @throws UnsupportedOperationException from this default only, when an implementor has not
     *                                      overridden it
     */
    default @NotNull Optional<T> getByExternalId(@NotNull String externalId) {
        throw new UnsupportedOperationException(
                "getByExternalId(String) has no implementation yet on "
                        + getClass().getName()
                        + " — the running override lands with kekrop-database-core; "
                        + "this default exists only for additive source compatibility until then.");
    }

    /**
     * Starts an upsert of {@code candidate} by a unique key: {@code upsert(c).onConflict("field", ...)}
     * followed by the terminal {@code ignore()}, {@code replace()} or {@code update(change)} ({@link
     * KekropUpsert}).
     *
     * <p><b>{@code default}, not abstract — deliberately additive</b>, for the same reason as {@link
     * #getByExternalId}: {@code org.kekrop.database.core.crud.TableController} is the one real
     * implementor and overrides it; the body below only keeps an implementor that does not override it
     * compiling.
     *
     * @param candidate the entity to insert or write over an existing row, never persisted (id {@code null})
     * @return the first upsert step
     * @throws KekropDatabaseException       if {@code candidate} is {@code null} or already persisted
     * @throws UnsupportedOperationException from this default only, when an implementor has not
     *                                       overridden it
     */
    default @NotNull KekropUpsert<T> upsert(@NotNull T candidate) {
        throw new UnsupportedOperationException(
                "upsert(T) has no implementation on "
                        + getClass().getName()
                        + " — the running override lives in kekrop-database-core's TableController.");
    }
}
