### DATABASE-CORE-COLLATION-1 — The declared collation of a column is part of the model, and a difference from the actual one is an ordinary schema difference
- **kind:** req
- **depends:** DATABASE-COLLATION-1, DATABASE-CORE-RECONCILE-5, DATABASE-CORE-RECONCILE-6, DATABASE-STRICT-3

The introspection reports each column's actual collation, and a MANAGED column whose declared collation differs from its actual one is a difference of the column, planned as one `AlterColumnLength` (DATABASE-CORE-RECONCILE-5) and handled by the table's schema mode like any other difference; in strict mode it is applied, since it is not destructive (DATABASE-STRICT-3). Applying the difference leaves every index of the column with the new collation, and a second reconciliation of the unchanged model plans nothing.

### DATABASE-CORE-COLLATION-2 — A column with no declared collation never has its actual collation compared
- **kind:** req
- **depends:** DATABASE-COLLATION-1, DATABASE-CORE-COLLATION-1

Whatever collation such a column has in the database, it is no difference and plans nothing, so a model without the member reconciles exactly as before.

### DATABASE-CORE-COLLATION-3 — A declared collation the database does not have fails the open with a KekropDatabaseException before any DDL of that open
- **kind:** req
- **depends:** DATABASE-COLLATION-1, DATABASE-CORE-OPEN-7, DATABASE-CORE-OPEN-8

The check covers every declared collation of every MANAGED table of the model. A collation the connected database does not have fails `open(...)` with `KekropDatabaseException`, no new exception type, and the database is not registered. The message names the table, the column and the collation. The failure comes before the first statement of the reconciliation plan of that open, so a failed open leaves the schema as it found it.
