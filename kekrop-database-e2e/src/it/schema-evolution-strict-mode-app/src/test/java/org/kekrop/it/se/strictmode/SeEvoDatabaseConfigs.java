package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} this sandbox's own {@code *IT} suites open against — {@code
 * STRICT} (framework's own production default), named explicitly rather than
 * inherited from an ambiguous constructor default.
 */
final class SeEvoDatabaseConfigs {

    private SeEvoDatabaseConfigs() {
    }

    /**
     * @param databaseName the registry name to open under — also the key {@code
     *                      ChangeLogRegistry#discoverAndResolve} looks up a baked {@code ChangeLog} by; it must equal the
     *                      change-log directory name for a scenario that
     *                      has one ({@link #baselineWidgetPhysicalTableName}'s own {@code
     *                      se_evo_baseline_widget}), and is otherwise free-form, since {@code
     *                      SeEvoDivergentAccount}/{@code SeEvoLegacyMember} declare no change-log
     *                      directory at all — never the framework's own ambient default.
     */
    static @NotNull KekropDatabaseConfig strict(@NotNull String databaseName) {
        return config(databaseName, SchemaChangesMode.STRICT);
    }

    /**
     * QA gap-probe: the {@code auto} counterpart of {@link
     * #strict(String)} — same connection/pool/prefix defaults, {@link SchemaChangesMode#AUTO} instead —
     * so a scenario can open the identical fixture under both modes and compare what actually happens.
     */
    static @NotNull KekropDatabaseConfig auto(@NotNull String databaseName) {
        return config(databaseName, SchemaChangesMode.AUTO);
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull String databaseName,
                                                          @NotNull SchemaChangesMode mode) {
        SeEvoItConnectionConfig env = SeEvoItConnectionConfig.fromEnvironment();
        return new KekropDatabaseConfig(
                env.jdbcUrl(),
                env.user(),
                env.password(),
                null,
                databaseName,
                KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                mode);
    }

    static @NotNull String baselineWidgetPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_baseline_widget";
    }

    static @NotNull String divergentAccountPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_divergent_account";
    }

    static @NotNull String legacyMemberPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_legacy_member";
    }

    static @NotNull String historyPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "schema_history";
    }

    static @NotNull String widgetLegacyPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_widget_legacy";
    }

    static @NotNull String widgetRenamedPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_widget_renamed";
    }

    static @NotNull String trimmedRecordPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_trimmed_record";
    }

    static @NotNull String orphanLedgerPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "se_evo_orphan_ledger";
    }
}
