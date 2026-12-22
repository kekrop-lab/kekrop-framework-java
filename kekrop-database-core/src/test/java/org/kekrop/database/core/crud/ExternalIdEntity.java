package org.kekrop.database.core.crud;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} carrying the implicit, framework-owned {@code external_id} column
 * — standing in for a handler-generated entity, dedicated to {@link
 * CrudExecutorExternalIdTest} rather than added onto {@link TestEntity}: every OTHER fixture in this
 * package keeps a {@code TableMeta} with no {@code "external_id"} attribute at all, so {@code
 * CrudExecutor}'s external-id generation stays fully opt-in per table and every earlier assertion
 * is completely unaffected by it (see {@code CrudExecutor.hasExternalIdColumn}) — same
 * precedent as {@link VersionedEntity}/{@link TimestampedEntity}'s own Javadoc.
 */
final class ExternalIdEntity implements KekropEntity {

    private @Nullable Long id;
    private final @Nullable String name;
    private @Nullable String externalId;

    ExternalIdEntity(@Nullable Long id, @Nullable String name, @Nullable String externalId) {
        this.id = id;
        this.name = name;
        this.externalId = externalId;
    }

    @Override
    public @Nullable Long id() {
        return id;
    }

    @Nullable
    String name() {
        return name;
    }

    @Override
    public @Nullable String externalId() {
        return externalId;
    }

    void setId(long id) {
        this.id = id;
    }

    void setExternalId(@Nullable String externalId) {
        this.externalId = externalId;
    }
}
