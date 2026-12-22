package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.sql.ResultSet;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropEntity;

/**
 * Pins DATABASE-CORE-HOOKS-1: the hook methods of {@link EntityAccess} default to no-ops and
 * {@code snapshot(T)} defaults to {@code null}, so a hookless entity pays nothing.
 */
@DisplayName("EntityAccess hook defaults")
class EntityAccessDefaultsTest {

    private static final class Probe implements KekropEntity {}

    /** Implements only the abstract members, so every default is inherited. */
    private static final class BareAccess implements EntityAccess<Probe> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull Probe entity, @NotNull String attributeName) {
            return null;
        }

        @Override
        public void writeId(@NotNull Probe entity, long id) {}

        @Override
        public @Nullable Long versionValue(@NotNull Probe entity) {
            return null;
        }

        @Override
        public void writeVersion(@NotNull Probe entity, long version) {}

        @Override
        public @NotNull Probe fromRow(@NotNull ResultSet row) {
            return new Probe();
        }
    }

    @Test
    @DisplayName(
            "beforeInsert, beforeUpdate, beforeDelete and refreshSnapshot are empty defaults and snapshot "
                    + "defaults to null")
    void hookMethodsAreNoOpsAndSnapshotIsNull() {
        EntityAccess<Probe> access = new BareAccess();
        Probe entity = new Probe();

        assertThatCode(
                        () -> {
                            access.beforeInsert(entity);
                            access.beforeUpdate(entity, null);
                            access.beforeUpdate(entity, new Probe());
                            access.beforeDelete(entity);
                            access.refreshSnapshot(entity);
                            access.writeCreatedAt(entity, Instant.EPOCH);
                            access.writeUpdatedAt(entity, Instant.EPOCH);
                            access.writeExternalId(entity, "x");
                        })
                .doesNotThrowAnyException();
        assertThat(access.snapshot(entity)).isNull();
    }
}
