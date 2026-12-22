package org.kekrop.it.se.upgrade;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} this sandbox's own {@code *IT} suite opens against — {@code
 * STRICT} (framework's own production default), named explicitly rather than
 * inherited from an ambiguous constructor default.
 */
final class SeEvoDatabaseConfigs {

    private SeEvoDatabaseConfigs() {
    }

    /**
     * The registry name a {@link KekropDatabaseConfig} opens under is also the key {@code
     * ChangeLogRegistry#discoverAndResolve} looks up its baked {@code ChangeLog} by — it must
     * equal the change-log directory name ({@code kekrop/schema-changes/se_evo_customer/}), never the
     * framework's own ambient default, or the change log is silently never discovered at all.
     */
    private static final @NotNull String DATABASE_NAME = "se_evo_customer";

    static @NotNull KekropDatabaseConfig strict() {
        SeEvoItConnectionConfig env = SeEvoItConnectionConfig.fromEnvironment();
        return new KekropDatabaseConfig(
                env.jdbcUrl(),
                env.user(),
                env.password(),
                null,
                DATABASE_NAME,
                KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                SchemaChangesMode.STRICT);
    }

    static @NotNull String customerPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_customer";
    }

    static @NotNull String historyPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "schema_history";
    }
}
