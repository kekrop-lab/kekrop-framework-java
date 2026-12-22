### DATABASE-CORE-WHERE-1 — WhereResolver resolves a condition tree in one walk into a predicate and one ordered bind-value list
- **kind:** req
- **depends:** DATABASE-CONDITION-1, DATABASE-CORE-WHERE-18

`WhereResolver.resolve(entityClass, condition)` is the single entry point `ReadQuery.where` calls, eagerly, when a condition attaches to a chain: one walk of the whole tree, so no defect survives to `fetch()` or `count()`. It returns a `ResolvedWhere(predicate, values)` whose values are flattened into one list in left-to-right order, each `Comparison` or `In` entry holding the index of its value; `IsNull`, `IsNotNull`, `All` and `None` carry no value; the JSONB leaves flatten as DATABASE-CORE-WHERE-18 states. A `Not` wraps its resolved operand, and a deeply nested tree flattens in one walk.

### DATABASE-CORE-WHERE-2 — A field resolves through the field-to-column map and id resolves to the surrogate column typed LONG
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-1

The key `id` resolves to the surrogate id column with expected value type `ColumnType.LONG` (the closed set already has the right member, so there is no separate "id type" concept); every other key goes through `EntityRegistry.fieldNamesOf` and the attribute's `ColumnType`. An unknown field throws `KekropDatabaseException` naming the entity class and every known field including `id` (the same shape as `sortedBy`'s message). A mismatch between the field map and `TableMeta` is an `IllegalStateException`.

### DATABASE-CORE-WHERE-3 — Every value is type-checked against the attribute's ColumnType
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-2

`ColumnType.accepts(value.getClass())` must hold; otherwise `KekropDatabaseException` addressed by entity class, field, attribute type and the value's actual type, with the expected Java types. An `Integer` against a `LONG` attribute and a `Long` against an `INT` attribute both fail; `BigDecimal`, `Instant` and `LocalDate` resolve against `DECIMAL`, `TIMESTAMP` and `DATE`, a `String` against `JSONB` and a `java.util.UUID` against `UUID`; a value against `id` must be a `Long`. A failure anywhere in a nested tree fails the whole resolve.

### DATABASE-CORE-WHERE-4 — like and likeIgnoreCase apply only to STRING and TEXT and an ordering comparison fails on BOOL and JSONB
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-2

`like` and `likeIgnoreCase` on any other type, including `id`, `JSONB` and `UUID`, throw `KekropDatabaseException`; `LikeIgnoreCase` resolves, on `STRING` and `TEXT`, to a `WherePredicate.Comparison` with the operator `ILIKE` and one bound value index, as `Like` does with `LIKE`; `lt`, `lte`, `gt` and `gte` on a `BOOL` or `JSONB` attribute throw (no meaningful order) and resolve on every other type. An empty logical outcome such as `in()` is unrepresentable by the signature, so it never reaches the resolver as a defect.

### DATABASE-CORE-WHERE-5 — and drops an all() operand and short-circuits to none() on any none() operand without resolving its siblings
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-13, DATABASE-CONDITION-8

The simplification inspects the UNRESOLVED operands: an `all()` is dropped (vacuously true), the moment any operand is `none()`, whatever its position, the whole conjunction becomes `none()`, and no sibling's values reach the bind-value list. When every operand was dropped the result is `all()`; one remaining operand is returned unwrapped (an `And` of one is not constructible); two or more wrap as an ordinary `And`.

### DATABASE-CORE-WHERE-6 — or drops a none() operand and short-circuits to all() on any all() operand without resolving its siblings
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-5

The dual: a `none()` operand is dropped (vacuously false), any `all()` operand makes the whole disjunction `all()`, every operand dropped leaves `none()`, and one or several remaining operands unwrap or wrap exactly as for `and`.

### DATABASE-CORE-WHERE-7 — not(all()) is none(), not(none()) is all() and every other not wraps its operand
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-5

`all()` and `none()` standing alone resolve to `WherePredicate.All` and `None`, which carry no state. Any other `not(...)` resolves its operand and wraps it in an ordinary `Not`; a double negation yields two nested `Not`s.

### DATABASE-CORE-WHERE-8 — An enum value is converted to its stored name after the ordinary type check
- **kind:** req
- **depends:** DATABASE-CONDITION-7, DATABASE-CORE-WHERE-3, DATABASE-CORE-CRUD-10

`ColumnType.accepts` passes any enum type against `ENUM` (including a constant with its own class body), then `normalizeEnumValue` converts it to `Enum#name()` before it is flattened into the bind-value list, mirroring `CrudExecutor`'s write-side conversion (DATABASE-CORE-CRUD-10). Every other field type passes its value through unchanged.

### DATABASE-CORE-WHERE-9 — Every element of IN is checked, an empty IN resolves with no indexes and a repeated value keeps its own index
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-3, DATABASE-CONDITION-9

`In` resolves to `WherePredicate.In(column, type, indexes)` carrying the column's `ColumnType`; each element is type-checked and enum-normalized, and every occurrence of a repeated value appends its own entry. An empty list resolves with an empty index list. The same tree resolves independently against two different entity classes, and a failure against one leaves the tree reusable against another.

### DATABASE-CORE-WHERE-10 — Which column types bind IN as one array parameter is the dialect's decision and core stays neutral
- **kind:** info
- **depends:** DATABASE-POSTGRES-WHERE-7, DATABASE-POSTGRES-WHERE-8, DATABASE-POSTGRES-WHERE-9

`WhereResolver` and `CrudExecutor` resolve and bind whichever `BindSlot` kind the dialect actually emitted, with no opinion of their own about which `ColumnType`s get the array shape and which keep the expanded `IN (?, ...)`; `PostgresDialect`'s split is DATABASE-POSTGRES-WHERE-7, DATABASE-POSTGRES-WHERE-8 and DATABASE-POSTGRES-WHERE-9.

### DATABASE-CORE-WHERE-11 — A WhereArray slot binds every element as one array parameter through createArrayOf
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-10

The executor converts each element of the slot's `valueIndexes()` with the SAME `bindableValueOf(type, value)` an ordinary `Attribute` slot uses (never a second conversion table), calls `Connection.createArrayOf(sqlTypeName, elements)` and binds the result with `PreparedStatement.setArray`. It is therefore uncapped by the driver's per-statement bind-parameter count whatever the filter list's size. `sqlTypeName` is an opaque string to core (for example PostgreSQL's bare `varchar` or `int8`), never interpreted or validated, keeping the physical type name a dialect concern.

### DATABASE-CORE-WHERE-12 — WhereValue slots bind by index into the flattened list whatever order the dialect renders them
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-1, DATABASE-CORE-CRUD-11

`CrudExecutor` binds `where.values().get(index)` for a `BindSlot.WhereValue(index)` with the conversion and explicit SQL type of the `ColumnType` owning that index (DATABASE-CORE-CRUD-11); the slot carries the index, never the value. A dialect that reorders its placeholders still binds each value correctly, and a comparison followed by an array `IN` binds each at the correct position.

### DATABASE-CORE-WHERE-13 — The simplification inspects the unresolved tree so that a discarded operand wastes no bind index
- **kind:** info

The simplification inspects the unresolved `KekropCondition`, never a resolved `WherePredicate`, so that the short-circuit happens before a sibling operand's values are appended to the flattened list and a discarded operand wastes no bind index.

### DATABASE-CORE-WHERE-15 — The executor passes the resolved predicate to the select and count builders and the unfiltered shape is the null case
- **kind:** info

`Dialect.pagedSelectSql` and `Dialect.countSql` take a `@Nullable WherePredicate`: one select builder and one count builder, with `null` meaning no `WHERE` at all, so the unfiltered count is the `null` case. Where-values are bound by the ordinary `bindSlots` walk. No bound where value is ever `null`, because the `= NULL` trap is closed upstream at `KekropCondition` construction.

### DATABASE-CORE-WHERE-16 — A JSONB attribute accepts eq, notEq, in, isNull and isNotNull with String values and compares by jsonb equality
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-3, DATABASE-CORE-WHERE-4, DATABASE-CORE-WHERE-17, DATABASE-POSTGRES-WHERE-9, DATABASE-TYPE-15

`eq`, `notEq`, `in`, `isNull` and `isNotNull` resolve against a `JSONB` attribute; `like`, `likeIgnoreCase` and the ordering comparisons on it are refused by DATABASE-CORE-WHERE-4, and the JSONB operators of DATABASE-CORE-WHERE-17 are the only others. The comparison is the database's `jsonb` equality, semantic and not textual: two documents that differ only in whitespace or key order are equal. `IN` binds for `JSONB` as DATABASE-POSTGRES-WHERE-9 states.

### DATABASE-CORE-WHERE-17 — A JSONB operator on an attribute that is not JSONB is refused at the where call
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-2, DATABASE-CORE-WHERE-4, DATABASE-CONDITION-12, DATABASE-CONDITION-13, DATABASE-QUERY-12

`Contains`, `ContainedBy`, `HasKey`, `HasAnyKey`, `HasAllKeys` and every path leaf (`PathCompare`, `PathIn`, `PathIsNull`, `PathIsNotNull`) resolve only against a `JSONB` attribute. On any other type, including `id` and `STRING`, `resolve` throws `KekropDatabaseException` addressed by entity class, field, attribute type and operator, eagerly at `where(...)` and before any SQL (DATABASE-QUERY-12); a failure anywhere in a nested tree fails the whole resolve. An unknown field fails as DATABASE-CORE-WHERE-2. Text comparison of a document's content goes through a path leaf; `like`, `likeIgnoreCase` and the ordering comparisons directly on the `JSONB` attribute stay refused (DATABASE-CORE-WHERE-4).

### DATABASE-CORE-WHERE-18 — The JSONB leaves resolve to their own predicates whose bind values flatten left to right, path elements before the compared values
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-1, DATABASE-CORE-WHERE-9, DATABASE-CORE-WHERE-17

The counterparts are `WherePredicate.Contains(column, valueIndex)`, `ContainedBy(column, valueIndex)`, `HasKey(column, valueIndex)`, `HasAnyKey(column, keyIndexes)`, `HasAllKeys(column, keyIndexes)`, `PathComparison(column, pathIndexes, operator, valueIndex)` (the `Operator` of the plain comparison), `PathIn(column, pathIndexes, valueIndexes)`, `PathIsNull(column, pathIndexes)` and `PathIsNotNull(column, pathIndexes)`. Every key, path element and compared value is its own entry of the flattened list, in the order it is rendered: path elements first, then the compared values. The `json` of `Contains` and `ContainedBy` is typed `ColumnType.JSONB`; every key, path element and path-compared value is typed `ColumnType.TEXT` and is checked as a `String`. `PathIn` resolves with an empty `valueIndexes` for an empty list, as DATABASE-CORE-WHERE-9.

### DATABASE-CORE-WHERE-19 — contains is jsonb containment, containedBy its inverse, and the key operators match top-level keys and top-level array string elements
- **kind:** req
- **depends:** DATABASE-CONDITION-12

`contains(json)` matches a row whose document contains `json` by PostgreSQL's `@>` semantics: every key and value of `json` present, at any depth of nested objects, and an array of `json` contained when each of its elements is contained in some element of the document array. `containedBy(json)` matches the inverse (`<@`). `hasKey(key)` matches a document that has `key` as a top-level object key or as a top-level array string element; `hasAnyKey` matches when at least one listed key is such, `hasAllKeys` when every listed key is. A key inside a nested object does not match. A `NULL` document matches none of them.

### DATABASE-CORE-WHERE-20 — path compares the text at the path, a missing path is NULL and an invalid json argument surfaces as KekropDatabaseException at execution
- **kind:** req
- **depends:** DATABASE-CONDITION-6, DATABASE-CONDITION-13, DATABASE-CORE-CRUD-19

A path leaf reads the value at the path as text (PostgreSQL `#>>`; a string value without its quotes, a number or boolean as its literal text, a JSON `null`, a missing path and a `NULL` document all as SQL `NULL`) and applies the string operators to that text. `PathIsNull` therefore matches a missing path and `PathIsNotNull` a present one, and `PathCompare` with `NOT_EQ` excludes a missing path as DATABASE-CONDITION-6 states. A `json` argument of `contains` or `containedBy` that is not valid JSON is not refused at `where(...)`, since the framework has no JSON parser: the database rejects it when `fetch()` or `count()` runs, and the failure reaches the caller as `KekropDatabaseException` naming the table and its `JSONB` columns, never a raw driver exception (DATABASE-CORE-CRUD-19).

### DATABASE-CORE-WHERE-21 — A UUID attribute accepts eq, notEq, in, isNull and isNotNull and the ordering comparisons with java.util.UUID values
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-3, DATABASE-CORE-WHERE-4, DATABASE-POSTGRES-WHERE-9, DATABASE-TYPE-19, DATABASE-CONDITION-3

`eq`, `notEq`, `in`, `isNull` and `isNotNull` resolve against a `UUID` attribute with `java.util.UUID` values, and `lt`, `lte`, `gt` and `gte` resolve on it as on every type outside `BOOL` and `JSONB` (DATABASE-CORE-WHERE-4). A `String` value is refused by DATABASE-CORE-WHERE-3, never parsed into a UUID. `like` and `likeIgnoreCase` on a `UUID` attribute throw as on any other non-text attribute (DATABASE-CORE-WHERE-4). `IN` binds for `UUID` as DATABASE-POSTGRES-WHERE-9 states.

### DATABASE-CORE-WHERE-22 — Every condition leaf over a BYTES attribute is refused while the condition is resolved, before any SQL
- **kind:** req
- **depends:** DATABASE-CORE-WHERE-2, DATABASE-CORE-WHERE-4, DATABASE-TYPE-21

A comparison, `in`, `isNull`, `isNotNull`, `like`, `likeIgnoreCase` or ordering leaf whose field is a `BYTES` attribute throws `KekropDatabaseException` addressed by entity class and field, in the same eager walk that resolves the rest of the tree (DATABASE-CORE-WHERE-2) and so at the `where(...)` call, never at `fetch()` or `count()`; no SQL is issued. The refusal precedes the value type check, so a `byte[]` operand does not make a `BYTES` leaf valid.
