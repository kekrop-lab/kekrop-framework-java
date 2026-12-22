package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the PostgreSQL value of {@code Dialect.trigramSupportDdl()}.
 */
@DisplayName("PostgresDialect.trigramSupportDdl")
class PostgresDialectTrigramSupportTest {

    // Pins DATABASE-CORE-DIALECT-29, DATABASE-POSTGRES-DDL-24.
    @Test
    @DisplayName(
            "returns exactly the one idempotent CREATE EXTENSION IF NOT EXISTS pg_trgm statement")
    void trigramSupportDdlIsTheIdempotentCreateExtensionStatement() {
        assertThat(new PostgresDialect().trigramSupportDdl())
                .containsExactly("CREATE EXTENSION IF NOT EXISTS pg_trgm");
    }
}
