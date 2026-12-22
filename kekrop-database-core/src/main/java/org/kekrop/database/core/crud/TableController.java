package org.kekrop.database.core.crud;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropQuery;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.KekropUpsert;
import org.kekrop.database.SortDirection;
import org.kekrop.paging.KekropPage;

/**
 * The core-side implementation of {@link KekropTableController} ({@code
 * DATABASE-CORE-CRUD-15}): {@link #get} is exactly this entity's select-by-id, run
 * through the shared {@link CrudExecutor} of the owning {@code KekropDatabase}. Hand-written core Java,
 * never handler-generated against {@link KekropTableController}, so it may carry a type parameter.
 *
 * <p><b>The paged read chain starts here.</b> {@link
 * #sortedBy}/{@link #page}/{@link #where}/{@link #fetch}/{@link #count}/{@link #fetchPage} each
 * delegate to a fresh {@link ReadQuery#start}, the chain's immutable step implementation; this
 * controller holds no chain state, matching {@link KekropQuery}'s contract that each step returns a NEW
 * spec object. {@code count} goes through {@link ReadQuery#start} rather than {@link
 * CrudExecutor#count(Class)} directly, so a {@code where(...)}-filtered chain can be counted too, while
 * the unfiltered {@code db.table(X).count} stays unfiltered (an absent {@code where} step means no
 * filter).
 *
 * <p>Instances are immutable and safe to share between threads.
 *
 * @param <T> the entity type this controller looks up
 */
public final class TableController<T extends KekropEntity> implements KekropTableController<T> {

    private final @NotNull Class<T> entityClass;
    private final @NotNull CrudExecutor executor;

    /**
     * Creates the controller for {@code entityClass} over the shared {@code executor}.
     *
     * @param entityClass the entity class this controller looks up
     * @param executor    the shared executor of the owning {@code KekropDatabase}
     * @throws NullPointerException if {@code entityClass} or {@code executor} is {@code null}
     */
    public TableController(@NotNull Class<T> entityClass, @NotNull CrudExecutor executor) {
        this.entityClass = Objects.requireNonNull(entityClass, "entityClass");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public @NotNull Optional<T> get(long id) {
        return executor.get(entityClass, id);
    }

    /**
     * Overrides {@link KekropTableController#getByExternalId}'s default, which throws
     * {@link UnsupportedOperationException}; delegates to {@link CrudExecutor#getByExternalId}, whose
     * Javadoc holds the contract and the exceptions.
     */
    @Override
    public @NotNull Optional<T> getByExternalId(@NotNull String externalId) {
        return executor.getByExternalId(entityClass, externalId);
    }

    /**
     * Starts an upsert; see {@link KekropTableController#upsert}. Validates the candidate eagerly, the key
     * at {@code onConflict}, and executes at the terminal.
     */
    @Override
    public @NotNull KekropUpsert<T> upsert(@NotNull T candidate) {
        return Upsert.start(entityClass, executor, candidate);
    }

    @Override
    public long count() {
        return ReadQuery.start(entityClass, executor).count();
    }

    @Override
    public @NotNull KekropQuery<T> sortedBy(@NotNull String fieldName) {
        return ReadQuery.start(entityClass, executor).sortedBy(fieldName);
    }

    @Override
    public @NotNull KekropQuery<T> sortedBy(
            @NotNull String fieldName, @NotNull SortDirection direction) {
        return ReadQuery.start(entityClass, executor).sortedBy(fieldName, direction);
    }

    @Override
    public @NotNull KekropQuery<T> page(int page, int size) {
        return ReadQuery.start(entityClass, executor).page(page, size);
    }

    @Override
    public @NotNull KekropQuery<T> where(@NotNull KekropCondition condition) {
        return ReadQuery.start(entityClass, executor).where(condition);
    }

    @Override
    public @NotNull List<T> fetch() {
        return ReadQuery.start(entityClass, executor).fetch();
    }

    @Override
    public @NotNull KekropPage<T> fetchPage(int page, int size) {
        return ReadQuery.start(entityClass, executor).fetchPage(page, size);
    }

    @Override
    public long delete() {
        // A table-level delete() has no where(...) and is therefore always refused
        // (DATABASE-QUERY-21); it
        // goes through the chain's start so the refusal is the one ReadQuery owns.
        return ReadQuery.start(entityClass, executor).delete();
    }
}
