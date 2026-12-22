package org.kekrop.database;

/**
 * Per-table schema reconciliation policy ({@code DATABASE-SCHEMAMODE-1}), selected via
 * {@link Table#schemaMode}.
 *
 * <p>Top-level enum, sibling of {@link ColumnType} in this package.
 */
public enum SchemaMode {

    /**
     * The framework owns this table outright: reconciliation makes it match the model exactly
     * ({@code DATABASE-SCHEMAMODE-2}).
     */
    MANAGED,

    /**
     * The user owns this table's DDL entirely. Core generates CRUD only and never touches the schema;
     * there is no parsing or diffing of user-written DDL under this mode.
     */
    MANUAL
}
