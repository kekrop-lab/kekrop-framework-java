package org.kekrop.it.cross.entity;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} every {@code *IT} suite in this sandbox opens against — one
 * shared place so the connection parameters and the framework defaults (table-name prefix, pool size,
 * orphan-drop policy) are never duplicated per test class. Mirrors {@code sample-app}'s own
 * {@code SampleDatabaseConfigs} (copied, not shared — see {@link CrossModuleConnectionConfig}'s javadoc).
 */
final class CrossModuleDatabaseConfigs {

    private CrossModuleDatabaseConfigs() {
    }

    /**
     * A {@link KekropDatabaseConfig} pointed at {@link CrossModuleConnectionConfig#fromEnvironment()},
     * with {@code dialect = null} (exactly one {@code Dialect} — {@code PostgresDialect} — is on this
     * sandbox's classpath, so {@code DialectResolver} auto-selects it) and every other component left at
     * the framework's own documented default.
     */
    static @NotNull KekropDatabaseConfig fromEnvironment() {
        CrossModuleConnectionConfig env = CrossModuleConnectionConfig.fromEnvironment();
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

    /**
     * The physical table name {@link Player} reconciles under: the framework default prefix
     * ({@code kekrop_}) plus the snake_case-derived logical table name ({@code player}).
     */
    static @NotNull String playerPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "player";
    }

    /**
     * The physical table name {@link Monster} reconciles under: the framework default prefix
     * ({@code kekrop_}) plus the snake_case-derived logical table name ({@code monster}).
     */
    static @NotNull String monsterPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "monster";
    }

    /**
     * The physical table name {@link Vault} reconciles under: the framework default prefix
     * ({@code kekrop_}) plus the snake_case-derived logical table name ({@code vault}).
     */
    static @NotNull String vaultPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "vault";
    }

    /**
     * The physical table name {@link Beacon} reconciles under: the framework default prefix
     * ({@code kekrop_}) plus the snake_case-derived logical table name ({@code beacon}).
     */
    static @NotNull String beaconPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "beacon";
    }
}
