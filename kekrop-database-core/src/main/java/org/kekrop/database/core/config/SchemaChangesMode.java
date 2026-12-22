package org.kekrop.database.core.config;

/**
 * The {@code database.schema-changes} reconciliation mode ({@code
 * DATABASE-CORE-STRICT-1}), selected via {@link
 * KekropDatabaseConfig#schemaChanges()}.
 *
 * <p>Top-level enum of {@code kekrop-database-core}'s own config package — unlike {@link
 * org.kekrop.database.SchemaMode} (a per-table policy an application declares via {@code @Table}), this
 * mode is a whole-database runtime setting read only by {@link KekropDatabaseConfigLoader} and {@code
 * org.kekrop.database.core.schema.SchemaReconciler}, never referenced from application-facing annotation
 * code — hence it lives here rather than in the {@code kekrop-database} module.
 */
public enum SchemaChangesMode {

    /**
     * The default. A planned destructive {@code SchemaOperation} — one that
     * changes or destroys existing data, and is not itself framework-owned (the seeding triple,
     * {@code external_id} path) — fails {@code open(...)} instead of executing, naming what is
     * missing and suggesting change-log entry text. Nothing in the plan is executed when any operation is
     * refused this way — the whole plan, not only the offending operation(s).
     */
    STRICT,

    /**
     * Reconcile-and-drop ({@code DATABASE-CORE-STRICT-1}): every planned operation — destructive or
     * not — executes unconditionally. Intended for
     * throw-away databases (local development, a disposable integration-test schema), never a database
     * holding data nobody can afford to lose.
     */
    AUTO
}
