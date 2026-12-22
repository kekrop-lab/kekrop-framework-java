### DATABASE-POSTGRES-COLLATION-1 — A column with a declared collation renders COLLATE followed by the collation quoted as an identifier
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-5, DATABASE-COLLATION-1

In `CREATE TABLE` and in `AddColumn` the column definition becomes `<name> <physical type> COLLATE "<name>"[ NOT NULL]`. The collation is always quoted as an identifier, with a double quote inside the name doubled, and is never spliced unquoted. A column with no declared collation renders no `COLLATE`.

### DATABASE-POSTGRES-COLLATION-2 — Introspection reads each column's collation by name from pg_catalog
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-1, DATABASE-CORE-COLLATION-1

The actual collation of a text column is read from `pg_attribute.attcollation` joined to `pg_collation`, so the reconciliation compares it with the declared name (DATABASE-CORE-COLLATION-1). Reading it adds no unmatchable marker to any index.

### DATABASE-POSTGRES-COLLATION-3 — A collation counts as present when pg_collation lists it for the encoding of the connected database or for any encoding
- **kind:** req
- **depends:** DATABASE-CORE-COLLATION-3

The existence test of DATABASE-CORE-COLLATION-3 asks the connected database's own `pg_collation`, never a list kept in the framework, so a collation provided by the server build or created by an administrator is accepted. A row counts only when its `collencoding` is `-1` (any encoding) or the encoding of the connected database. A name listed only for another encoding is unusable there and fails the open exactly like an unknown one: the same exception and message shape, before any DDL.
