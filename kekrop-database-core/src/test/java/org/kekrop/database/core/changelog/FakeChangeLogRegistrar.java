package org.kekrop.database.core.changelog;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A real {@link java.util.ServiceLoader} test provider for {@link ChangeLogRegistryDiscoveryTest}:
 * registered via {@code
 * src/test/resources/META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar}, so {@link
 * ChangeLogRegistry#discoverAndResolve}'s real {@link java.util.ServiceLoader}-backed path has at least
 * one genuine discovery to exercise (precedent: {@code
 * org.kekrop.database.core.dialect.FakeServiceLoaderDialect} for {@code Dialect}). Public with a public
 * no-arg constructor, as the {@link ChangeLogRegistrar} contract requires.
 *
 * <p><b>Registers under a deliberately distinctive database name</b> ({@link #DATABASE_NAME}) so this
 * provider — discovered on every {@link ChangeLogRegistry#discoverAndResolve} call across the WHOLE
 * {@code kekrop-database-core} test module, since {@link java.util.ServiceLoader} discovery is global to
 * the classpath — never collides with an unrelated test's own {@link
 * org.kekrop.database.core.config.KekropDatabaseConfig#name()}.
 */
public final class FakeChangeLogRegistrar implements ChangeLogRegistrar {

    /** The distinctive database name this provider's own {@link ChangeLog} registers under. */
    public static final @NotNull String DATABASE_NAME =
            "kekrop-changelog-registry-discovery-test-db";

    @Override
    public void registerAll() {
        ChangeLogRegistry.register(new ChangeLog(DATABASE_NAME, List.of(), List.of(), List.of()));
    }
}
