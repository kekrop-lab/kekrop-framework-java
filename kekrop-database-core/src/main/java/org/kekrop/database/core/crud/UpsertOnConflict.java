package org.kekrop.database.core.crud;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropUpsertOnConflict;

/**
 * The core-side second upsert step: candidate and validated key columns fixed, the terminals delegate to
 * {@link CrudExecutor}. Immutable; nothing in this step's state is specific to one terminal.
 *
 * @param <T> the entity type
 */
final class UpsertOnConflict<T extends KekropEntity> implements KekropUpsertOnConflict<T> {

    private final @NotNull Class<T> entityClass;
    private final @NotNull CrudExecutor executor;
    private final @NotNull T candidate;
    private final @NotNull List<@NotNull String> keyColumns;

    UpsertOnConflict(
            @NotNull Class<T> entityClass,
            @NotNull CrudExecutor executor,
            @NotNull T candidate,
            @NotNull List<@NotNull String> keyColumns) {
        this.entityClass = entityClass;
        this.executor = executor;
        this.candidate = candidate;
        this.keyColumns = List.copyOf(keyColumns);
    }

    @Override
    public boolean ignore() {
        return executor.upsertIgnore(entityClass, candidate, keyColumns);
    }

    @Override
    public @NotNull T replace() {
        return executor.upsertReplace(entityClass, candidate, keyColumns);
    }

    @Override
    public @NotNull T update(@NotNull Consumer<T> change) {
        Objects.requireNonNull(change, "change");
        return executor.upsertUpdate(entityClass, candidate, keyColumns, change);
    }
}
