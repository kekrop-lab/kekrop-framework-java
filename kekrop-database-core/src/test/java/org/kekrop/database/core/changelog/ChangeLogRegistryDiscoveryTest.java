package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CORE-RUNNER-13.
/**
 * Bucket-A contract oracle for {@link ChangeLogRegistry}'s real {@link java.util.ServiceLoader}-backed
 * discovery path: {@link FakeChangeLogRegistrar} is a genuine {@code
 * META-INF/services}-registered provider (precedent: {@code
 * org.kekrop.database.core.dialect.DialectResolverTest}'s own real-{@code ServiceLoader} coverage,
 * alongside {@code FakeServiceLoaderDialect}).
 */
@DisplayName("ChangeLogRegistry ServiceLoader discovery")
class ChangeLogRegistryDiscoveryTest {

    @Test
    @DisplayName(
            "discoverAndResolve finds a real ServiceLoader-registered provider's own ChangeLog, by "
                    + "its declared database name")
    void discoverAndResolveFindsTheRegisteredProvidersChangeLog() {
        ChangeLog changeLog =
                ChangeLogRegistry.discoverAndResolve(FakeChangeLogRegistrar.DATABASE_NAME);

        assertThat(changeLog).isNotNull();
        assertThat(changeLog.databaseName()).isEqualTo(FakeChangeLogRegistrar.DATABASE_NAME);
    }

    @Test
    @DisplayName("discoverAndResolve returns null for a database name no provider ever declared")
    void discoverAndResolveReturnsNullForAnUndeclaredDatabaseName() {
        ChangeLog changeLog =
                ChangeLogRegistry.discoverAndResolve("no-provider-ever-declares-this-name");

        assertThat(changeLog).isNull();
    }

    @Test
    @DisplayName(
            "register is idempotent per database name: a repeat registration of an already-known "
                    + "name is a silent no-op, never a duplicate-registration error")
    void registerIsIdempotentPerDatabaseName() {
        ChangeLog first =
                ChangeLogRegistry.discoverAndResolve(FakeChangeLogRegistrar.DATABASE_NAME);
        // A second discovery pass re-invokes every provider's own registerAll() again - must not
        // throw.
        ChangeLog second =
                ChangeLogRegistry.discoverAndResolve(FakeChangeLogRegistrar.DATABASE_NAME);

        assertThat(second).isSameAs(first);
    }
}
