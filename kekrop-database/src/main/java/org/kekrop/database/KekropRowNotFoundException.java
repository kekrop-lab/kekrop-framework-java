package org.kekrop.database;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thrown when a by-id write path found no row to act on.
 *
 * <p>This is the <b>general</b> "no row matched this id" condition, not a delete-specific type; the
 * ordinary {@code delete} throws it. The entity class and the id are exposed as typed accessors,
 * {@link #entityClass} and {@link #id}, mirroring {@link KekropOptimisticLockException}.
 *
 * <p><b>What this is NOT.</b> An UPDATE by id affecting 0 rows keeps throwing {@link
 * KekropOptimisticLockException}, never this type ({@code DATABASE-EXCEPTION-6}).
 */
public class KekropRowNotFoundException extends KekropDatabaseException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would
     * change silently on any edit to it. This class is never actually serialized (it is thrown and
     * read as a message), so the value carries no compatibility history — it exists to keep the
     * declaration stable and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]}
     * warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    private final @NotNull Class<?> entityClass;
    private final @NotNull Long id;

    /**
     * Creates the exception for the given entity class and id, with a message derived from both.
     *
     * @param entityClass the entity class whose row was not found
     * @param id          the id that matched no row
     */
    public KekropRowNotFoundException(@NotNull Class<?> entityClass, @NotNull Long id) {
        this(entityClass, id, null);
    }

    /**
     * Creates the exception for the given entity class and id, with a message derived from both, and
     * an underlying cause.
     *
     * @param entityClass the entity class whose row was not found
     * @param id          the id that matched no row
     * @param cause       the underlying cause
     */
    public KekropRowNotFoundException(
            @NotNull Class<?> entityClass, @NotNull Long id, @Nullable Throwable cause) {
        super(message(entityClass, id), cause);
        this.entityClass = Objects.requireNonNull(entityClass, "entityClass must not be null");
        this.id = Objects.requireNonNull(id, "id must not be null");
    }

    private static @NotNull String message(@NotNull Class<?> entityClass, @NotNull Long id) {
        Objects.requireNonNull(entityClass, "entityClass must not be null");
        Objects.requireNonNull(id, "id must not be null");
        return "No " + entityClass.getName() + " row with id " + id + " was found.";
    }

    /**
     * The entity class whose row was not found.
     *
     * @return the entity class
     */
    public @NotNull Class<?> entityClass() {
        return entityClass;
    }

    /**
     * The id that matched no row.
     *
     * @return the id
     */
    public @NotNull Long id() {
        return id;
    }
}
