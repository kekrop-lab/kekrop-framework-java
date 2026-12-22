package org.kekrop.database.core.raw;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link ProbeEntity} — standing in for a
 * handler-generated implementation. Reads every column strictly by name (the
 * contract {@link EntityAccess#fromRow} now documents), never by position, so a missing column fails
 * with an {@link SQLException} — the shape {@link RawExecutor#queryAs} translates into its own
 * addressed exception.
 */
final class ProbeEntityAccess implements EntityAccess<ProbeEntity> {

    /**
     * Counts {@link #refreshSnapshot} invocations — lets {@link RawExecutorTest} assert that
     * {@code queryAs} refreshes each materialized entity's snapshot exactly once, mirroring {@code
     * CrudExecutor.get}/{@code list}. Reset per test via {@link RawExecutorTest}'s own setup, since
     * {@code EntityRegistry} registration (and this instance) is process-wide/{@code @BeforeAll}.
     */
    int refreshSnapshotCalls;

    @Override
    public @Nullable Object attributeValue(
            @NotNull ProbeEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "name" -> entity.name();
            case "active" -> entity.active();
            default -> throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        };
    }

    @Override
    public void writeId(@NotNull ProbeEntity entity, long id) {
        throw new UnsupportedOperationException("writeId() is never exercised by RawExecutorTest");
    }

    @Override
    public @NotNull ProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String name = (String) row.getObject("name");
        Boolean active = (Boolean) row.getObject("active");
        return new ProbeEntity(id, name, active);
    }

    @Override
    public void refreshSnapshot(@NotNull ProbeEntity entity) {
        refreshSnapshotCalls++;
    }

    @Override
    public @Nullable Long versionValue(@NotNull ProbeEntity entity) {
        throw new UnsupportedOperationException(
                "versionValue() is never exercised by RawExecutorTest");
    }

    @Override
    public void writeVersion(@NotNull ProbeEntity entity, long version) {
        throw new UnsupportedOperationException(
                "writeVersion() is never exercised by RawExecutorTest");
    }
}
