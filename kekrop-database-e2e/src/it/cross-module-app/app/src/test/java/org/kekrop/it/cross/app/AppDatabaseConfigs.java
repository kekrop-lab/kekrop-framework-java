package org.kekrop.it.cross.app;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} {@link AppAssemblyIT} opens against — one shared place so
 * the connection parameters and the framework defaults (table-name prefix, pool size, orphan-drop
 * policy) are never duplicated per test. Mirrors {@code entity-module}'s own {@code
 * CrossModuleDatabaseConfigs} (copied, not shared — see {@link AppConnectionConfig}'s javadoc).
 */
final class AppDatabaseConfigs {

    private AppDatabaseConfigs() {
    }

    /**
     * A {@link KekropDatabaseConfig} pointed at {@link AppConnectionConfig#fromEnvironment()}, with
     * {@code dialect = null} (exactly one {@code Dialect} — {@code PostgresDialect} — is on this
     * module's classpath, so {@code DialectResolver} auto-selects it) and every other component left
     * at the framework's own documented default.
     */
    static @NotNull KekropDatabaseConfig fromEnvironment() {
        AppConnectionConfig env = AppConnectionConfig.fromEnvironment();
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
     * The physical table name {@link org.kekrop.it.cross.entity.Player} (entity-module) reconciles
     * under: the framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table
     * name ({@code player}).
     */
    static @NotNull String playerPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "player";
    }

    /**
     * The physical table name {@link org.kekrop.it.cross.second.Note} (second-entity-module)
     * reconciles under: the framework default prefix ({@code kekrop_}) plus the snake_case-derived
     * logical table name ({@code note}).
     */
    static @NotNull String notePhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "note";
    }
}
