### DATABASE-COLLATION-1 — An attribute may declare a collation, only on a STRING or TEXT column, and an undeclared one means none
- **kind:** req
- **depends:** DATABASE-TYPE-1, DATABASE-ANNOTATION-5, DATABASE-HANDLER-VALIDATION-23

`@Attribute.collation()` names the collation of the column by its database name (for example `ru-x-icu`). The default `""` means none declared: the column behaves as a column without the member, and the database's own default collation applies. A collation is allowed on `STRING` and `TEXT` attributes only; on any other type it is a build error (DATABASE-HANDLER-VALIDATION-23).

### DATABASE-COLLATION-2 — An index on a column and a sortedBy over it follow the column's declared collation with no further declaration
- **kind:** req
- **depends:** DATABASE-COLLATION-1

A text ordering over a column with a declared collation (an index on the column, or `sortedBy` of the query API) uses that collation, ascending and descending. No per-query, per-index or per-sort collation exists: a collation is chosen per column only, and nondeterministic collations and a collation of the whole database are not features of the framework.
