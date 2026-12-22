package org.kekrop.database;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thrown when a save-time write conflicts with a row already changed by someone else since this
 * entity was last synchronised with the database.
 *
 * <p>The entity class and the id are exposed as typed accessors, {@link #entityClass} and
 * {@link #id}; the message states what happened in the consumer's terms, never in terms of the SQL that
 * detected it ({@code DATABASE-EXCEPTION-4}).
 *
 * <p>Scope note: this class is only the app-facing type; the conflict is detected and this exception
 * thrown by {@code kekrop-database-core}'s {@code CrudExecutor} ({@code DATABASE-CORE-LOCKING-3}).
 */
public class KekropOptimisticLockException extends KekropDatabaseException {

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
     * @param entityClass the entity class whose persisted row was concurrently changed
     * @param id          the id of the conflicting row
     */
    public KekropOptimisticLockException(@NotNull Class<?> entityClass, @NotNull Long id) {
        this(entityClass, id, null);
    }

    /**
     * Creates the exception for the given entity class and id, with a message derived from both, and
     * an underlying cause.
     *
     * @param entityClass the entity class whose persisted row was concurrently changed
     * @param id          the id of the conflicting row
     * @param cause       the underlying cause
     */
    public KekropOptimisticLockException(
            @NotNull Class<?> entityClass, @NotNull Long id, @Nullable Throwable cause) {
        super(message(entityClass, id), cause);
        this.entityClass = Objects.requireNonNull(entityClass, "entityClass must not be null");
        this.id = Objects.requireNonNull(id, "id must not be null");
    }

    private static @NotNull String message(@NotNull Class<?> entityClass, @NotNull Long id) {
        Objects.requireNonNull(entityClass, "entityClass must not be null");
        Objects.requireNonNull(id, "id must not be null");
        return "The "
                + entityClass.getName()
                + " row with id "
                + id
                + " was changed by someone else since this entity was last synchronised with the database.";
    }

    /**
     * The entity class whose persisted row was concurrently changed.
     *
     * @return the entity class
     */
    public @NotNull Class<?> entityClass() {
        return entityClass;
    }

    /**
     * The id of the conflicting row.
     *
     * @return the id
     */
    public @NotNull Long id() {
        return id;
    }
}
