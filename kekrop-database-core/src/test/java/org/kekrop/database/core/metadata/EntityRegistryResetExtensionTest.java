package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;

/**
 * Bucket-A contract oracle for {@link EntityRegistryResetExtension}: calling {@code
 * afterAll(...)} clears {@link EntityRegistry} exactly like a direct {@link EntityRegistry#reset}
 * call would — this is the seam every other package's test class actually relies on.
 */
@DisplayName("EntityRegistryResetExtension")
class EntityRegistryResetExtensionTest {

    private static final class ProbeEntity implements KekropEntity {}

    @AfterEach
    void resetRegistry() {
        EntityRegistry.reset();
    }

    @Test
    @DisplayName("afterAll() clears a registration made before it ran")
    void afterAllClearsAPriorRegistration() {
        EntityRegistry.register(
                ProbeEntity.class,
                new TableMeta("probe", SchemaMode.MANAGED, List.of(), List.of()));

        new EntityRegistryResetExtension().afterAll(null);

        assertThatThrownBy(() -> EntityRegistry.metaOf(ProbeEntity.class))
                .isInstanceOf(org.kekrop.database.KekropDatabaseException.class);
        assertThat(EntityRegistry.all()).isEmpty();
    }
}
