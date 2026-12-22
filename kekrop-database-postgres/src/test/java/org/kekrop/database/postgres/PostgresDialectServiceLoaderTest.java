package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DialectResolver;

/**
 * Real {@link java.util.ServiceLoader} discovery for {@link PostgresDialect} (precedent, fact DATABASE-POSTGRES-STRUCTURE-3): the module's own {@code
 * META-INF/services/org.kekrop.database.core.dialect.Dialect} registration file, exercised end-to-end
 * through {@link DialectResolver#resolve(String)}. Since this module ships only one {@code Dialect}
 * implementation, it is also the sole discovered candidate on this module's own test classpath, so both
 * the name-selection and the auto-select path are exercised here.
 */
@DisplayName("PostgresDialect ServiceLoader discovery (discovery contract)")
class PostgresDialectServiceLoaderTest {

    @Test
    @DisplayName(
            "PostgresDialect is discovered via a real META-INF/services registration and selected by name")
    void isDiscoveredAndSelectedByName() {
        Dialect resolved = DialectResolver.resolve(PostgresDialect.NAME);

        assertThat(resolved).isInstanceOf(PostgresDialect.class);
        assertThat(resolved.name()).isEqualTo("postgres");
    }

    @Test
    @DisplayName(
            "PostgresDialect auto-selects when it is the sole discovered dialect and none is configured")
    void autoSelectsWhenSoleDiscoveredDialect() {
        Dialect resolved = DialectResolver.resolve(null);

        assertThat(resolved).isInstanceOf(PostgresDialect.class);
    }
}
