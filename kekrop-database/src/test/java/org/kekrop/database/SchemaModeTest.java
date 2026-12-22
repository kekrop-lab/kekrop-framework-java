package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

// Pins DATABASE-SCHEMAMODE-1.
/**
 * Pins the {@link SchemaMode} contract from the contract: the closed two-value
 * set, in the exact order the policy documents them.
 */
class SchemaModeTest {

    @Test
    void closedSetHasExactlyManagedAndManual() {
        assertThat(SchemaMode.values()).containsExactly(SchemaMode.MANAGED, SchemaMode.MANUAL);
    }
}
