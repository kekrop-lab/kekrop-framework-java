package org.kekrop.it.sample;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * Builds the {@link KekropDatabaseConfig} every {@code *IT} suite in this sandbox opens against — one
 * shared place so the connection parameters and the framework defaults (table-name prefix, pool size,
 * orphan-drop policy) are never duplicated per test class.
 */
final class SampleDatabaseConfigs {

    private SampleDatabaseConfigs() {
    }

    /**
     * A {@link KekropDatabaseConfig} pointed at {@link SampleItConnectionConfig#fromEnvironment()}, with
     * {@code dialect = null} (exactly one {@code Dialect} — {@code PostgresDialect} — is on this sandbox's
     * classpath, so {@code DialectResolver} auto-selects it) and every other component left at the
     * framework's own documented default.
     */
    static @NotNull KekropDatabaseConfig fromEnvironment() {
        SampleItConnectionConfig env = SampleItConnectionConfig.fromEnvironment();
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
     * The physical table name {@code Product} reconciles under: the framework default prefix ({@code
     * kekrop_}) plus the snake_case-derived logical table name ({@code product}).
     */
    static @NotNull String productPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "product";
    }

    /**
     * The physical table name {@link AuditedItem} reconciles under: the framework default prefix ({@code
     * kekrop_}) plus the snake_case-derived logical table name ({@code audited_item}).
     */
    static @NotNull String auditedItemPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "audited_item";
    }

    /**
     * The physical table name {@link WidgetEntity} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name
     * ({@code widget_entity}).
     */
    static @NotNull String widgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "widget_entity";
    }

    /**
     * The physical table name {@link GadgetEntity} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name
     * ({@code gadget_entity}).
     */
    static @NotNull String gadgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "gadget_entity";
    }

    /**
     * The physical table name {@link StampedGadgetEntity} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name
     * ({@code stamped_gadget_entity}).
     */
    static @NotNull String stampedGadgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "stamped_gadget_entity";
    }

    /**
     * The physical table name {@link TrackedWidgetEntity} reconciles under (QA
     * execution pass): the framework default prefix ({@code kekrop_}) plus the snake_case-derived
     * logical table name ({@code tracked_widget_entity}).
     */
    static @NotNull String trackedWidgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "tracked_widget_entity";
    }

    /**
     * The physical table name {@link TrackedGadgetEntity} reconciles under (QA
     * execution pass): the framework default prefix ({@code kekrop_}) plus the snake_case-derived
     * logical table name ({@code tracked_gadget_entity}).
     */
    static @NotNull String trackedGadgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "tracked_gadget_entity";
    }

    /**
     * The physical table name {@link StampedAuditedItem} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name ({@code
     * stamped_audited_item}).
     */
    static @NotNull String stampedAuditedItemPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "stamped_audited_item";
    }

    /**
     * The physical table name {@link MembershipEntity} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name ({@code
     * membership_entity}).
     */
    static @NotNull String membershipEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "membership_entity";
    }

    /**
     * The physical table name {@link ExternalIdEntity} reconciles: the
     * framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name ({@code
     * external_id_entity}).
     */
    static @NotNull String externalIdEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "external_id_entity";
    }

    /**
     * The physical table name {@link ExternalIdGadgetEntity} reconciles:
     * the framework default prefix ({@code kekrop_}) plus the snake_case-derived logical table name
     * ({@code external_id_gadget_entity}).
     */
    static @NotNull String externalIdGadgetEntityPhysicalTableName() {
        return KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX + "external_id_gadget_entity";
    }
}
