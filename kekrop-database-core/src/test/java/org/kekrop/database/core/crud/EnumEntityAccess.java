package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link EnumEntity} — standing in for a
 * handler-generated implementation. Attribute access is a plain equality check on the logical
 * attribute name: {@link EnumEntity} carries exactly one non-id attribute ({@code status}), so a
 * {@code switch} here would have too few branches to be one (unlike {@link TestEntityAccess}'s own
 * multi-attribute precedent shape, where a real switch earns its keep).
 */
final class EnumEntityAccess implements EntityAccess<EnumEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull EnumEntity entity, @NotNull String attributeName) {
        if ("status".equals(attributeName)) {
            return entity.status();
        }
        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
    }

    @Override
    public void writeId(@NotNull EnumEntity entity, long id) {
        entity.setId(id);
    }

    @Override
    public @NotNull EnumEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String status = (String) row.getObject("status");
        return new EnumEntity(id, status == null ? null : EnumEntity.Status.valueOf(status));
    }

    // EnumEntity's own TableMeta carries no "version" attribute (own CrudExecutor gate skips the
    // whole optimistic-lock path unless the table declares one) — never exercised by
    // CrudExecutorEnumTest.
    @Override
    public @Nullable Long versionValue(@NotNull EnumEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull EnumEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }
}
