package org.kekrop.database.core.crud;

import java.time.Instant;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} whose own attributes happen to be named {@code created_at}/{@code
 * updated_at} WITHOUT either one being the framework-owned marker
 * — the in-module regression fixture for the collision the {@code kekrop-database-e2e}
 * {@code AuditedItem} sample entity exposed: a table that merely uses these column names for
 * its own, unrelated purpose must be completely untouched by {@code CrudExecutor}'s stamping,
 * exactly as it always behaved. Dedicated to {@link CrudExecutorTimestampTest} rather than
 * reusing {@link TimestampedEntity}, since the two fixtures need opposite {@link
 * org.kekrop.database.core.metadata.AttributeMeta#createdAtColumn()}/{@link
 * org.kekrop.database.core.metadata.AttributeMeta#updatedAtColumn()} markers on the very same column
 * names, and {@link org.kekrop.database.core.metadata.EntityRegistry} rejects a duplicate registration
 * of the same entity class.
 */
final class UserOwnedTimestampNamedEntity implements KekropEntity {

    private @Nullable Long id;
    // Neither timestamp is ever reassigned after construction:
    // UserOwnedTimestampNamedEntityAccess's
    // writeCreatedAt/writeUpdatedAt deliberately throw rather than write back (they must never be
    // called — see the class Javadoc), and this fixture carries no setter for either field.
    private final @Nullable Instant createdAt;
    private final @Nullable Instant updatedAt;

    UserOwnedTimestampNamedEntity(
            @Nullable Long id, @Nullable Instant createdAt, @Nullable Instant updatedAt) {
        this.id = id;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    @Override
    public @Nullable Long id() {
        return id;
    }

    @Nullable
    Instant createdAtField() {
        return createdAt;
    }

    @Nullable
    Instant updatedAtField() {
        return updatedAt;
    }

    void setId(long id) {
        this.id = id;
    }
}
