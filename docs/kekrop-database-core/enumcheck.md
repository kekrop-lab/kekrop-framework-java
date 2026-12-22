### DATABASE-CORE-ENUMCHECK-1 — The startup scan reports every stored value that matches no constant of its column's enum
- **kind:** req

For every registered `TableMeta` (`MANAGED` and `MANUAL` alike) and every `ENUM` attribute, `EnumColumnValidator.validate` issues one `SELECT DISTINCT <column> FROM <prefix+table> WHERE <column> IS NOT NULL` through a plain `Statement` (no value is bound), compares each stored name with the enum's constant names and, if any do not match, throws `KekropDatabaseException` naming the table, the column, the count, every offending value and the enum's known constants. A clean column and a column holding only `NULL` pass; a table without an `ENUM` attribute issues no query; two tables issue one query per enum column.

### DATABASE-CORE-ENUMCHECK-2 — A failing validation query and a missing enum class are addressed failures
- **kind:** req
- **depends:** DATABASE-CORE-ENUMCHECK-1

A `SQLException` (for example a `MANUAL` table whose physical table does not exist) becomes `KekropDatabaseException` naming the table, the column and the enum, with the cause, never a raw `SQLException`; an `ENUM` attribute carrying no `enumClass` is a `KekropDatabaseException` saying the generated registrar's contract was violated.

### DATABASE-CORE-ENUMCHECK-3 — The scan fails the boot instead of waiting for a request to read the offending row
- **kind:** info
- **depends:** DATABASE-CORE-ENUMCHECK-1, DATABASE-CORE-OPEN-6

`JdbcValues.enumValue`'s per-row check fires only when some caller reads the offending row, the worst moment in a running application. It iterates registered metadata, never generated code, taking the class from `AttributeMeta.enumClass()`; it runs on the reconciler's connection right after reconciliation and before registration (DATABASE-CORE-OPEN-6). A `SELECT DISTINCT` is bounded by the column's real cardinality, never a full table scan in the JVM.

### DATABASE-CORE-ENUMCHECK-4 — The scan has no opt-out flag
- **kind:** info

There is no configuration switch for the scan: the boot cost, one `SELECT DISTINCT` per enum column per `open(...)`, is deliberate.
