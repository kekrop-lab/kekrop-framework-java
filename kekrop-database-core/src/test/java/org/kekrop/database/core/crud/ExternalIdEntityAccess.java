package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link ExternalIdEntity} — standing in for a
 * handler-generated implementation. Unlike every other {@code EntityAccess} fixture in this package,
 * {@link #writeExternalId} is a REAL override, not the inherited no-op default: {@link
 * CrudExecutorExternalIdTest} exercises {@code CrudExecutor}'s write-path generation through it
 * directly. {@link #attributeValue} deliberately has NO {@code "external_id"} arm — the whole point of
 * {@link org.kekrop.database.core.metadata.AttributeMeta#externalIdColumn()}'s marker is that {@code
 * CrudExecutor} never reads through {@link #attributeValue} for this column at all (there is no user
 * field to read); a call reaching this method for {@code "external_id"} would itself be a defect this
 * fixture deliberately cannot mask.
 */
final class ExternalIdEntityAccess implements EntityAccess<ExternalIdEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull ExternalIdEntity entity, @NotNull String attributeName) {
        if ("name".equals(attributeName)) {
            return entity.name();
        }
        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
    }

    @Override
    public void writeId(@NotNull ExternalIdEntity entity, long id) {
        entity.setId(id);
    }

    @Override
    public @NotNull ExternalIdEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String name = (String) row.getObject("name");
        String externalId = (String) row.getObject("external_id");
        return new ExternalIdEntity(id, name, externalId);
    }

    // ExternalIdEntity's own TableMeta carries no "version" attribute — never exercised by
    // CrudExecutorExternalIdTest (same precedent as TestEntityAccess's own throwing stubs).
    @Override
    public @Nullable Long versionValue(@NotNull ExternalIdEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull ExternalIdEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeExternalId(@NotNull ExternalIdEntity entity, @NotNull String externalId) {
        entity.setExternalId(externalId);
    }
}
