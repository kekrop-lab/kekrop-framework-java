### DATABASE-POSTGRES-WHERE-1 — And, Or and Not render parenthesized, joined with AND and OR
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-18, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.And` renders `(<a> AND <b> ...)`, `Or` renders `(<a> OR <b> ...)`, and `Not` renders `NOT (<operand>)`, recursively to any depth. Rendering is an exhaustive `switch` over the sealed `WherePredicate` tree, so a missing case is a compile error.

### DATABASE-POSTGRES-WHERE-2 — A comparison renders column, operator and one placeholder through the closed Operator set
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.Comparison` renders `<column> <op> ?` with `EQ` as `=`, `NOT_EQ` as `<>`, `LT` as `<`, `LTE` as `<=`, `GT` as `>`, `GTE` as `>=`, `LIKE` as `LIKE` and `ILIKE` as `ILIKE` (the case-insensitive match of `likeIgnoreCase`), and adds one `BindSlot.WhereValue` carrying the comparison's value index.

### DATABASE-POSTGRES-WHERE-3 — IsNull and IsNotNull render IS NULL and IS NOT NULL with no bind slot
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-18, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.IsNull` renders `<column> IS NULL` and `WherePredicate.IsNotNull` renders `<column> IS NOT NULL`.

### DATABASE-POSTGRES-WHERE-4 — One bind slot is emitted per rendered placeholder, left to right
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-14, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

The order of the slot list equals the order of the `?` placeholders in the rendered text, so a nested tree binds in textual order; a `??` escape (DATABASE-POSTGRES-WHERE-14) is not a placeholder and adds no slot. A predicate that renders no placeholder (`IS NULL`, `TRUE`, `FALSE`) adds no slot.

### DATABASE-POSTGRES-WHERE-5 — All renders the literal TRUE and None the literal FALSE
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-18, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.All` renders `TRUE` and `WherePredicate.None` renders `FALSE`; neither needs a bind slot.

### DATABASE-POSTGRES-WHERE-6 — An IN with no values renders FALSE for every column type and adds no bind slot
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.In` may carry an empty `valueIndexes` list. It renders the literal `FALSE`, which is valid SQL and matches no row, regardless of the column's `ColumnType`: never the syntactically invalid `column IN ()` and never an array bind slot with nothing to fill it.

### DATABASE-POSTGRES-WHERE-7 — A non-empty IN on an array-mapped column type renders column = ANY(?) with one WhereArray bind slot
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-18, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

The single slot is `BindSlot.WhereArray(valueIndexes, type, arrayTypeName)`; the rendering is uncapped, one array bind whatever the list's size.

### DATABASE-POSTGRES-WHERE-8 — The array element type name is the bare PostgreSQL type name of seven column types
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-7

`STRING` and `ENUM` map to `varchar`, `TEXT` to `text`, `INT` to `int4`, `LONG` to `int8`, `BOOL` to `bool` and `DECIMAL` to `numeric`, with no length or precision suffix (`createArrayOf` wants the bare name).

### DATABASE-POSTGRES-WHERE-9 — TIMESTAMP, DATE, JSONB and UUID keep the expanded column IN (?, ?, ...) with one WhereValue slot per value, and no column type fails fast
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

These four types have no array mapping, so a non-empty `In` renders `<column> IN (?, ?, ...)` and one `BindSlot.WhereValue` per entry; every `ColumnType` renders and binds a non-empty `In` without error.

### DATABASE-POSTGRES-WHERE-10 — TIMESTAMP, DATE, JSONB and UUID are not array-mapped because their scalar binds need conversions or type hints that createArrayOf cannot take
- **kind:** info
- **depends:** DATABASE-CORE-CRUD-10

The mapped seven are exactly the types whose scalar bind already passes the `CrudExecutor.bindableValueOf` output through unconverted (`STRING`, `TEXT`, `INT`, `LONG`, `BOOL`, `DECIMAL`) or converted to a plain `String` (`ENUM`), the object shapes `Connection.createArrayOf` accepts natively. `TIMESTAMP` needs `Instant` to `java.sql.Timestamp` (PgJDBC accepts no JSR-310 type for `timestamptz`) and `DATE` binds a `LocalDate` through `setObject(..., Types.DATE)` with a per-call type hint that `createArrayOf` lacks, so neither is array-mapped. `JSONB` is a `String` but binds with its own SQL type (DATABASE-CORE-CRUD-10), a per-call hint that `createArrayOf` lacks, so it is not array-mapped either; `UUID` is likewise left out and keeps the scalar bind of DATABASE-CORE-CRUD-10.

### DATABASE-POSTGRES-WHERE-11 — The array element mapping is deliberately narrower than the DDL mapping
- **kind:** info
- **depends:** DATABASE-POSTGRES-WHERE-8, DATABASE-POSTGRES-TYPES-1

The DDL mapping of DATABASE-POSTGRES-TYPES-1 yields `varchar(255)` or `numeric(19, 4)`, which is not a valid array type name, so the array element mapping is a separate mapping rather than a reuse of it.

### DATABASE-POSTGRES-WHERE-12 — Every element of the array is converted by the same bindableValueOf the scalar Attribute slot uses
- **kind:** info
- **depends:** DATABASE-POSTGRES-WHERE-7, DATABASE-CORE-WHERE-11

On the executor side (`CrudExecutor`, DATABASE-CORE-WHERE-11) the array elements go through the same `bindableValueOf(type, value)` as `BindSlot.Attribute`, never a second, independently maintained conversion table for the array path.

### DATABASE-POSTGRES-WHERE-13 — Contains and ContainedBy render the jsonb containment operators with a jsonb cast and one WhereValue slot
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-18, DATABASE-CORE-CRUD-10, DATABASE-CORE-DIALECT-19, DATABASE-CORE-DIALECT-20

`WherePredicate.Contains` renders `<column> @> ?::jsonb` and `WherePredicate.ContainedBy` renders `<column> <@ ?::jsonb`, each adding one `BindSlot.WhereValue` carrying the value index, bound with the `JSONB` conversion and SQL type of DATABASE-CORE-CRUD-10.

### DATABASE-POSTGRES-WHERE-14 — The key-existence predicates render the operator form with the doubled question mark escape
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-18, DATABASE-POSTGRES-WHERE-8

`WherePredicate.HasKey` renders `<column> ?? ?` with one `BindSlot.WhereValue`; `HasAnyKey` renders `<column> ??| ?` and `HasAllKeys` renders `<column> ??& ?`, each with one `BindSlot.WhereArray(keyIndexes, TEXT, "text")`, so the key list is one `text[]` parameter. The first `??` (`??|`, `??&`) is the JDBC escape for the PostgreSQL operator `?` (`?|`, `?&`) and the trailing `?` is the placeholder. The `jsonb_exists`, `jsonb_exists_any` and `jsonb_exists_all` functions are never rendered.

### DATABASE-POSTGRES-WHERE-15 — The operator form is chosen over the jsonb_exists functions because only the operator form can use a GIN index
- **kind:** info
- **depends:** DATABASE-POSTGRES-WHERE-4, DATABASE-POSTGRES-WHERE-14

A GIN index on a `jsonb` column serves the operators `?`, `?|` and `?&` but not the equivalent `jsonb_exists*` function calls. The cost of the operator form is that the PostgreSQL JDBC driver's statement parser must read `??` as one literal `?`, which it does for a prepared statement; the placeholder count and the slot list therefore ignore the escape (DATABASE-POSTGRES-WHERE-4).

### DATABASE-POSTGRES-WHERE-16 — The path predicates render the parenthesized path accessor, the path as one text array slot first
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-18, DATABASE-POSTGRES-WHERE-2, DATABASE-POSTGRES-WHERE-3, DATABASE-POSTGRES-WHERE-6, DATABASE-POSTGRES-WHERE-7

With `<path>` for `(<column> #>> ?)` and `BindSlot.WhereArray(pathIndexes, TEXT, "text")` as the first slot of each: `PathComparison` renders `<path> <op> ?` with the operator text of DATABASE-POSTGRES-WHERE-2 and one `BindSlot.WhereValue`; `PathIsNull` renders `<path> IS NULL` and `PathIsNotNull` renders `<path> IS NOT NULL`, with no slot beyond the path slot; a non-empty `PathIn` renders `<path> = ANY(?)` with a second `BindSlot.WhereArray(valueIndexes, TEXT, "text")`. An empty `PathIn` renders `FALSE` with no slot, the path slot included, as DATABASE-POSTGRES-WHERE-6.

### DATABASE-POSTGRES-WHERE-17 — LIKE and ILIKE render with no ESCAPE clause, so the backslash is the escape character whatever standard_conforming_strings is
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-2

The pattern is a bound parameter, so a backslash in it reaches the server as data and never passes through string-literal parsing. With no `ESCAPE` clause, PostgreSQL's `LIKE` and `ILIKE` take the backslash as the escape character: `\%`, `\_` and `\\` match a literal percent sign, underscore and backslash, so a pattern from `LikePattern` matches its raw text literally.
