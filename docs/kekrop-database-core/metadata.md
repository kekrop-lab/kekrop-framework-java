### DATABASE-CORE-METADATA-1 — TableMeta, AttributeMeta and IndexMeta are write-once records, not kekrop-model builders
- **kind:** info

They are the runtime twin of the `@Table`/`@Attribute`/`@Index` annotation contract: Java 21 records, not the kekrop-model builder, `seal()` and ReadOnly idiom, because descriptors are write-once value carriers, not incrementally built AST. Compact constructors do `Objects.requireNonNull` plus `List.copyOf` defensive copies; value equality comes free, which the diff engine and tests use.

### DATABASE-CORE-METADATA-2 — TableMeta is an immutable value compared by value with order-significant attributes
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-1

Its attribute and index lists are unmodifiable copies (empty lists are legal); equality is by value, independent of the source list implementation, and attribute order is significant.

### DATABASE-CORE-METADATA-3 — TableMeta.name is the logical prefix-free name and the prefix is applied only when SQL text is built
- **kind:** info
- **depends:** DATABASE-CORE-METADATA-2, DATABASE-CORE-CRUD-1

The name has snake_case derivation and explicit overrides already applied but not the runtime table-name prefix, which is per-installation configuration applied by core when SQL or DDL text is built (DATABASE-CORE-CRUD-1). `attributes()` holds the user attributes plus the implicit framework-owned columns, in declaration order: `version`, and, when their `@Table` flags are set, `created_at`, `updated_at` and `external_id`.

### DATABASE-CORE-METADATA-4 — The implicit version column is a list entry in attributes but the surrogate id never is
- **kind:** info
- **depends:** DATABASE-CORE-LOCKING-1

Every entity gets a hidden, unannotated `version` column (`LONG`, nullable uniformly), baked by the handler as an ordinary `AttributeMeta` appended last, so schema reconciliation creates it like any other column. The asymmetry with `id` is deliberate: `id` is generated-key machinery addressed through its own `BindSlot.Id` lane, owned by the descriptor's consumers (SQL builder, diff engine), while `version` must flow through DDL and reconciliation, so it must be a list entry. The conflict-detection write path itself is DATABASE-CORE-LOCKING-1.

### DATABASE-CORE-METADATA-5 — AttributeMeta rejects a column marked as more than one framework-owned column with IllegalArgumentException
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-8

`createdAtColumn`, `updatedAtColumn` and `externalIdColumn` are mutually exclusive: any two set together throw `IllegalArgumentException` (not `KekropDatabaseException`) naming the attribute. Each marker alone, and none, is accepted.

### DATABASE-CORE-METADATA-6 — The descriptors enforce structural sanity only and the runtime trusts baked input
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-1

`AttributeMeta` accepts an empty reference table as distinct from `null`; it does not validate parameter applicability against the type (extreme `length`/`precision`/`scale` values are accepted). Semantic validation (type and parameter applicability, reference-target existence) is the handler's build-time job. `length`, `precision` and `scale` hold resolved values only: the framework defaults are already applied at bake or introspection time, so `-1` means only inapplicable to the type, never undecided.

### DATABASE-CORE-METADATA-7 — A reference is held as a logical table name and never as a class
- **kind:** info

`AttributeMeta.referenceTable` is a `@Nullable String` (`null` means not a reference): desired and actual schema share one model, so the same descriptor shape must be producible by dialect introspection, which has no classes to hand. Class-to-table-name resolution happens once, at bake time, in the handler. `AttributeMeta` carries no Java field name either; all field access is generated code fixed at build time, so the runtime model carries database-side facts only.

### DATABASE-CORE-METADATA-8 — The framework-owned column markers exist so that a column is never recognized by its name
- **kind:** info

`createdAtColumn`/`updatedAtColumn` disambiguate a real naming collision: a user's own attribute can legitimately be named `created_at`. `externalIdColumn` exists for a different reason: the column's final schema shape is genuinely `NOT NULL` (unlike `version`, kept permanently nullable to avoid needing a marker), yet its value is unknown until `CrudExecutor` generates it, so the shared `notNull` pre-check needs an explicit signal to skip it.

### DATABASE-CORE-METADATA-9 — AttributeMeta defaults every omitted newer component to false or null
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-8

A descriptor built without the framework-owned markers or without `enumClass` defaults each missing marker (`createdAtColumn`, `updatedAtColumn`, `externalIdColumn`) to `false` and `enumClass` to `null`, so a descriptor written before those components existed means what it always meant.

### DATABASE-CORE-METADATA-10 — enumClass is the one component that is a real Class and introspection leaves it null
- **kind:** info
- **depends:** DATABASE-CORE-ENUMCHECK-1

It is filled by the generated registrar for every `ColumnType.ENUM` attribute with a class literal off the attribute's own declared field type, and left `null` for every non-`ENUM` attribute and by dialect introspection, which cannot recover it because an `ENUM` column renders the same `varchar` DDL as `STRING`. The one reader is the startup validation scan (DATABASE-CORE-ENUMCHECK-1).

### DATABASE-CORE-METADATA-11 — IndexMeta needs at least one column
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-1

An index with an empty column list is rejected with `KekropDatabaseException`. Duplicate column names are not rejected, column order is significant for equality, and a `where` of `""` means no predicate.

### DATABASE-CORE-METADATA-12 — IndexMeta carries no name, as the annotation does not
- **kind:** info
- **depends:** DATABASE-CORE-METADATA-11, DATABASE-ANNOTATION-14, DATABASE-CORE-RECONCILE-6

The physical name belongs to reconciliation and the dialect; reconciliation compares an index by `(columns, unique, where, method, operatorClass, nullsNotDistinct)` (DATABASE-CORE-RECONCILE-6).

### DATABASE-CORE-METADATA-14 — IndexMeta is an internal record whose canonical constructor takes six components, and a three-argument constructor builds a plain BTREE definition
- **kind:** info
- **depends:** DATABASE-CORE-METADATA-13

`IndexMeta` is a core-internal value carrier with no consumer outside the reactor, so its canonical constructor `(columns, unique, where, method, operatorClass, nullsNotDistinct)` and its record pattern are not a stability promise to applications. The three-argument constructor `(columns, unique, where)` stays for a plain `BTREE` definition without the flag (DATABASE-CORE-METADATA-13).

### DATABASE-CORE-METADATA-13 — IndexMeta carries the index method, the GIN operator class and the nullsNotDistinct flag, defaulting to BTREE, JSONB_OPS and false
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-11, DATABASE-ANNOTATION-18, DATABASE-ANNOTATION-19

An index definition holds an `IndexMethod`, a `GinOperatorClass` and a `nullsNotDistinct` flag besides its columns, uniqueness and predicate; all three take part in equality, and an index built without stating them is `BTREE` with `JSONB_OPS` and `false`. Whether a combination is legal (a `GIN` index with a `JSONB` operator class over non-`JSONB` columns, a `GIN` index with `TRGM_OPS` over columns that are not `STRING` or `TEXT`, a unique `GIN` index, `JSONB_PATH_OPS` or `TRGM_OPS` on `BTREE`, `nullsNotDistinct` without `unique` or on `GIN`) is a build-time check of the handler, never of the metadata.

### DATABASE-CORE-METADATA-15 — The shorter IndexMeta constructors stay, and a new index member extends the canonical constructor
- **kind:** info
- **depends:** DATABASE-CORE-METADATA-14

The constructors `(columns, unique, where)` for a plain `BTREE` definition and `(columns, unique, where, method, operatorClass)` for a definition without the `nullsNotDistinct` flag stay. A new index member extends the canonical constructor, and the shorter ones keep their meaning by defaulting it.

### DATABASE-CORE-METADATA-16 — The additional public AttributeMeta constructors exist only for source compatibility and are not extended further
- **kind:** info
- **depends:** DATABASE-CORE-METADATA-9, DATABASE-CORE-METADATA-15

`AttributeMeta` has, besides its canonical constructor, shorter public constructors that omit the newer components (DATABASE-CORE-METADATA-9) and one that takes the collation without the framework-owned column markers. They only keep existing callers compiling and each delegates to the canonical constructor; a further component extends the canonical constructor and adds no constructor of its own.
