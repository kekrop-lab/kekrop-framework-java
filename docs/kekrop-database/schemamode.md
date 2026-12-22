### DATABASE-SCHEMAMODE-1 — SchemaMode is a closed top-level enum of exactly MANAGED and MANUAL
- **kind:** req

`SchemaMode` is a top-level enum, sibling of `ColumnType`, with exactly the constants `MANAGED` and `MANUAL`. It is selected per table through `@Table.schemaMode()` and is a per-table declaration, not the whole-database `database.schema-changes` setting.

### DATABASE-SCHEMAMODE-2 — MANAGED means the framework owns the table and reconciles it to match the model exactly
- **kind:** info
- **depends:** DATABASE-SCHEMAMODE-1, DATABASE-CORE-RECONCILE-1, DATABASE-CORE-RECONCILE-6, DATABASE-CORE-RECONCILE-14, DATABASE-CORE-ORPHAN-1, DATABASE-CORE-ORPHAN-3

A `MANAGED` table is reconciled so that it matches the model exactly. How model columns, indexes and foreign keys, and orphan tables and columns are treated is DATABASE-CORE-RECONCILE-14, DATABASE-CORE-RECONCILE-6, DATABASE-CORE-ORPHAN-1 and, for an explicitly empty table-name prefix, DATABASE-CORE-ORPHAN-3; the behaviour as a whole is DATABASE-CORE-RECONCILE-1 and its neighbours.

### DATABASE-SCHEMAMODE-3 — MANUAL means the user owns the DDL and core generates CRUD only
- **kind:** info
- **depends:** DATABASE-SCHEMAMODE-1, DATABASE-CORE-ORPHAN-4

Core never touches the schema of a `MANUAL` table; there is no parsing or diffing of user-written DDL. Its registered name still counts as known, so it is never reported as an orphan (DATABASE-CORE-ORPHAN-4).
