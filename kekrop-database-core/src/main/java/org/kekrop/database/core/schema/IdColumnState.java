package org.kekrop.database.core.schema;

/**
 * The introspected shape of a table's framework-owned surrogate id column ({@code
 * DATABASE-CORE-OPERATION-6}): reported per table by {@link
 * org.kekrop.database.core.dialect.Dialect#introspect}, alongside {@link ActualTable}.
 *
 * <p><b>Never auto-healed</b> ({@code DATABASE-CORE-RECONCILE-21}): {@link #MISSING} or {@link
 * #MALFORMED} fails {@link SchemaReconciler} fast; this state is reported, never repaired.
 */
public enum IdColumnState {

    /** The id column exists with the expected shape (framework-owned identity/sequence primary key). */
    OK,

    /** The table exists under the configured prefix but has no id column at all. */
    MISSING,

    /** The table has an id column, but it does not have the expected shape (e.g. not a primary key). */
    MALFORMED
}
