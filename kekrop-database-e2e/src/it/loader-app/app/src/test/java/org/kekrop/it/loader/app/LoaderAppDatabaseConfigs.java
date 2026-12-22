package org.kekrop.it.loader.app;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} this sandbox puts into the {@link
 * org.kekrop.lifecycle.KekropModuleRegistry} (and, for the manual-path proof, opens directly) — one
 * shared place so the connection parameters and the framework defaults are never duplicated per test.
 * Mirrors {@code cross-module-app}'s own {@code AppDatabaseConfigs} (copied, not shared — see {@link
 * LoaderAppConnectionConfig}'s javadoc).
 */
final class LoaderAppDatabaseConfigs {

    private LoaderAppDatabaseConfigs() {
    }

    /**
     * A {@link KekropDatabaseConfig} pointed at {@link LoaderAppConnectionConfig#fromEnvironment()},
     * with {@code dialect = null} (exactly one {@code Dialect} — {@code PostgresDialect} — is on this
     * module's classpath, so {@code DialectResolver} auto-selects it) and every other component left at
     * the framework's own documented default. This sandbox declares no {@code @Table} entity, so schema
     * reconciliation at {@code open(...)} time has nothing to reconcile — the point here is the
     * lifecycle SPI, not CRUD.
     */
    static @NotNull KekropDatabaseConfig fromEnvironment() {
        LoaderAppConnectionConfig env = LoaderAppConnectionConfig.fromEnvironment();
        return new KekropDatabaseConfig(
                env.jdbcUrl(),
                env.user(),
                env.password(),
                null,
                KekropDatabaseConfig.DEFAULT_NAME,
                KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                // A throwaway e2e sandbox database — never one holding data nobody can afford to lose
                // Named explicitly, never left to the deprecated 8-arg
                // constructor's own silent AUTO default.
                SchemaChangesMode.AUTO);
    }
}
