### DATABASE-CONDITION-1 — KekropCondition is a public immutable sealed tree built only through static factories
- **kind:** info
- **depends:** DATABASE-QUERY-12

Built exclusively through the static factories and the nested `Field` leaf-builder; the nested records live in the same file, so no `permits` clause is needed (the `SchemaOperation` and `BindSlot` precedent). Core traverses it with an exhaustive `switch`, so a new operator kind is a compile error in the resolver, not a silent gap. The tree is detached from any entity: it is built from plain field names and Java values, and attaching it with `KekropQuery.where(...)` validates it against one entity (DATABASE-QUERY-12).

### DATABASE-CONDITION-2 — Grouping is the tree's nesting and and, or need at least two operands even against direct construction
- **kind:** req
- **depends:** DATABASE-CONDITION-1

`and(first, second, rest...)` and `or(first, second, rest...)` are n-ary and need at least two operands; fewer is rejected even by direct construction of the `And` and `Or` records. `not(condition)` is unary. A mixed And/Or without explicit grouping cannot be built, so the flat-list-with-precedence ambiguity does not exist.

### DATABASE-CONDITION-3 — Field offers the closed scalar operator set eq, notEq, lt, lte, gt, gte, like, likeIgnoreCase, in, isNull and isNotNull plus the JSONB operators
- **kind:** req
- **depends:** DATABASE-CONDITION-1, DATABASE-CONDITION-12, DATABASE-CONDITION-13, DATABASE-CONDITION-16

`field(fieldName)` returns a mid-expression `Field` builder; each operator returns a completed immutable leaf record (`Eq`, `NotEq`, `Lt`, `Lte`, `Gt`, `Gte`, `Like`, `LikeIgnoreCase` (DATABASE-CONDITION-16), `In`, `IsNull`, `IsNotNull`), with `in(first, rest...)` collecting every value in order. The field name is the entity's Java field name or the special key `id` (expected value type `Long`). The JSONB operators `contains`, `containedBy`, `hasKey`, `hasAnyKey`, `hasAllKeys` and `path` are on the same builder and are DATABASE-CONDITION-12 and DATABASE-CONDITION-13; no other operator exists.

### DATABASE-CONDITION-4 — A null comparison value is rejected at construction, closing the = NULL trap
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-CONDITION-16

A `null` value in `eq`, `notEq`, `lt`, `lte`, `gt`, `gte`, `like` or `likeIgnoreCase`, or a `null` element of `in(...)`, throws `KekropDatabaseException` pointing at `isNull()` and `isNotNull()`, so SQL's never-true `= NULL` never reaches the database. The guard holds even against direct construction of a leaf.

### DATABASE-CONDITION-5 — The closed operator set has no between, LIKE sugar, case-insensitive matching on a path value, jsonpath, jsonb-returning accessor or numeric cast of a path value
- **kind:** info
- **depends:** DATABASE-CONDITION-3, DATABASE-CONDITION-12, DATABASE-CONDITION-13, DATABASE-CONDITION-16, DATABASE-PATTERN-2

The closed operator set has no `between` (use `gte` plus `lte`), no `startsWith`/`endsWith` and no `contains` on text (`contains` exists on a `JSONB` attribute only, DATABASE-CONDITION-12), and no `containsIgnoreCase` sugar: a case-insensitive substring match is `likeIgnoreCase` over a `contains` pattern (DATABASE-CONDITION-16, DATABASE-PATTERN-2). `PathField` has no `likeIgnoreCase`; a case-insensitive match on a value read through `path` goes to the raw lane. It has no jsonpath operator (`@?`, `@@`), no accessor returning `jsonb` (`->`) and no numeric cast of a value read through `path`, which compares as text (DATABASE-CONDITION-13); each of those goes to the raw lane.

### DATABASE-CONDITION-6 — notEq and not exclude rows whose attribute is NULL because of SQL three-valued logic
- **kind:** info
- **depends:** DATABASE-CONDITION-3

`NULL <> value` and `NOT (NULL = value)` are neither true nor false in SQL, so such a row is excluded both by a predicate and by its negation. Unlike the `= NULL` trap there is no API guard; a caller who wants `NULL` rows included ORs in an explicit `field(x).isNull()` next to the negated condition.

### DATABASE-CONDITION-7 — An enum constant is accepted directly as a value and converted later in core
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-TYPE-12, DATABASE-CORE-WHERE-8

`eq`, `notEq`, `lt`, `lte`, `gt`, `gte` and each element of `in` take a Java `enum` constant without a `.name()` call. `KekropCondition` stays an `Object`-typed API and performs no conversion; core resolves the value to its stored `Enum#name()` at bind time (DATABASE-CORE-WHERE-8).

### DATABASE-CONDITION-8 — all() matches every row and none() matches no row and both are stateless
- **kind:** req
- **depends:** DATABASE-CONDITION-1, DATABASE-CORE-WHERE-5, DATABASE-CORE-WHERE-6, DATABASE-CORE-WHERE-9

`all()` is for example an administrator's unrestricted visibility filter and `none()` an empty permitted-id grant. Each is a nested record carrying no state (every instance interchangeable) and composable with `and`, `or` and `not` like any other condition. Neither ever lifts the paging limit; each is only a filter.

### DATABASE-CONDITION-9 — Field.in(List) accepts an empty list and matches no row
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-CORE-WHERE-5, DATABASE-CORE-WHERE-6, DATABASE-CORE-WHERE-9

The `in(List)` overload accepts an empty list, which matches no row (the same outcome as `none()`), while still rejecting a `null` element; `KekropCondition.In` accepts an empty `values` list. `in(first, rest...)` still requires at least one value at compile time. Use the list overload when the size, possibly zero, is known only at runtime.

### DATABASE-CONDITION-10 — IN may render as one array bind parameter where the column type allows
- **kind:** info
- **depends:** DATABASE-CONDITION-9, DATABASE-CORE-WHERE-10

A dialect may render `In` as a single `= ANY(?)` array parameter instead of an expanded `IN (?, ?, ...)`. This is a rendering detail; the behaviour of `in(...)` is unaffected. Which column types get which shape is the dialect's decision (DATABASE-CORE-WHERE-10).

### DATABASE-CONDITION-11 — A new condition variant must be supported in every layer that switches over the tree
- **kind:** info
- **depends:** DATABASE-CONDITION-1

`KekropCondition` is sealed and lowered by an exhaustive `switch` in two more layers (`WhereResolver` and the dialect's where rendering), so a variant left unsupported in one leaves the next layer uncompilable.

### DATABASE-CONDITION-12 — Field offers contains, containedBy, hasKey, hasAnyKey and hasAllKeys as completed immutable leaves
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-CONDITION-14, DATABASE-CORE-WHERE-17, DATABASE-TYPE-15

`Field` has `public @NotNull KekropCondition contains(@Nullable String json)`, `containedBy(@Nullable String json)`, `hasKey(@Nullable String key)`, `hasAnyKey(@Nullable String first, @Nullable String @NotNull ... rest)` and `hasAllKeys(@Nullable String first, @Nullable String @NotNull ... rest)`. They return the leaf records `Contains(fieldName, json)`, `ContainedBy(fieldName, json)`, `HasKey(fieldName, key)`, `HasAnyKey(fieldName, keys)` and `HasAllKeys(fieldName, keys)`, where `keys` is an unmodifiable copy of `first` then `rest` in order. Each is valid only on a `JSONB` attribute (DATABASE-CORE-WHERE-17). The `json` text is the application's and is not parsed here (DATABASE-TYPE-15); the guards are DATABASE-CONDITION-14.

### DATABASE-CONDITION-13 — Field.path returns a PathField that offers the string operator set on the text at a JSONB path
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-CONDITION-9, DATABASE-CONDITION-12

`Field` has `public @NotNull KekropCondition.PathField path(@Nullable String first, @Nullable String @NotNull ... rest)`. `PathField` is a final builder like `Field` whose methods all take `String` and return completed leaves: `eq(String)`, `notEq(String)`, `lt(String)`, `lte(String)`, `gt(String)`, `gte(String)`, `like(String)`, `in(String first, String... rest)`, `in(List<String>)`, `isNull()` and `isNotNull()`. The leaves are `PathCompare(fieldName, path, operator, value)` with `operator` of the enum `KekropCondition.PathOperator` (nested in `KekropCondition`, not in `PathCompare`) holding `EQ`, `NOT_EQ`, `LT`, `LTE`, `GT`, `GTE`, `LIKE`, then `PathIn(fieldName, path, values)`, `PathIsNull(fieldName, path)` and `PathIsNotNull(fieldName, path)`; `path` is an unmodifiable copy of `first` then `rest`. A path element may be an array index as text, such as `"0"`. `in(List<String>)` accepts an empty list, which matches no row (DATABASE-CONDITION-9). Valid only on a `JSONB` attribute.

### DATABASE-CONDITION-14 — The JSONB operators reject a null argument, an empty key and an empty path at construction, even by direct construction of a leaf
- **kind:** req
- **depends:** DATABASE-CONDITION-12, DATABASE-CONDITION-13, DATABASE-CONDITION-4, DATABASE-CORE-WHERE-20

A `null` `json`, `key` or `path` element, and a `null` compared value or `null` element of `PathIn` values, throws `KekropDatabaseException` (a null compared value points at `isNull()` and `isNotNull()`, as DATABASE-CONDITION-4). An empty-string `key`, key-list element or path element throws, and so does an empty `keys` list or an empty `path` list given to a leaf record directly. An empty-string `json` is not refused here: validity of JSON text is the database's (DATABASE-CORE-WHERE-20). `PathIn` accepts an empty `values` list.

### DATABASE-CONDITION-15 — The leaf builder parameters that refuse null stay annotated @Nullable, so the caller gets the addressed refusal
- **kind:** info
- **depends:** DATABASE-CONDITION-4, DATABASE-CONDITION-14

The `Field` and `PathField` parameters that refuse `null` (the comparison value, the `likeIgnoreCase` pattern, `json`, `key`, a path element, a value element) are annotated `@Nullable`, not `@NotNull`. A `@NotNull` annotation would let static analysis or a caller's own null check bypass the framework's addressed `KekropDatabaseException`, which names the operator and points at `isNull()` and `isNotNull()`; the refusal is the contract, so the annotation states that `null` reaches the method. The JSONB leaves follow the same pattern as `eq` and `like`.

### DATABASE-CONDITION-16 — Field.likeIgnoreCase returns a LikeIgnoreCase leaf that matches a pattern like like but ignoring letter case
- **kind:** req
- **depends:** DATABASE-CONDITION-3, DATABASE-CONDITION-4, DATABASE-CORE-WHERE-4, DATABASE-POSTGRES-WHERE-2, DATABASE-PATTERN-2

`Field` has `public @NotNull KekropCondition likeIgnoreCase(@Nullable String pattern)`, returning the completed immutable leaf record `KekropCondition.LikeIgnoreCase(fieldName, pattern)`. The pattern syntax is that of `like` (`%` any run of characters, `_` exactly one, `\` the escape character) and the match ignores letter case; the PostgreSQL dialect renders it as `ILIKE` (DATABASE-POSTGRES-WHERE-2). It follows the rules of `like`: valid only on a `STRING` or `TEXT` attribute (DATABASE-CORE-WHERE-4), and a `null` pattern is refused even by direct construction of the leaf (DATABASE-CONDITION-4). A pattern built by `LikePattern.contains` (DATABASE-PATTERN-2) works with both `like` and `likeIgnoreCase`.