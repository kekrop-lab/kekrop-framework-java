### DATABASE-HANDLER-META-1 — The registrar bakes TableMeta, AttributeMeta and IndexMeta as new expressions with resolved literal arguments
- **kind:** req

The baked `TableMeta` is `new TableMeta(<logical table name>, SchemaMode.<constant>, <attribute list>, <index list>)`, the schema mode taken from `@Table.schemaMode` (`MANAGED` when absent from the bytecode). Only resolved values are baked, so the runtime never re-derives a default.

### DATABASE-HANDLER-META-2 — Names are the logical names resolved by the same machinery the validation used
- **kind:** req
- **depends:** DATABASE-HANDLER-NAMING-1

`TableMeta.name()` and each `AttributeMeta.name()` are the logical names, so a baked name cannot drift from what the sweep just checked.

### DATABASE-HANDLER-META-3 — An applicable but unspecified length, precision or scale is baked as the ColumnType default and an inapplicable one as -1
- **kind:** req
- **depends:** DATABASE-HANDLER-META-1

`-1` in the compiled annotation resolves to `ColumnType.defaultLength()`, `defaultPrecision()` or `defaultScale()` at bake time; an inapplicable parameter is always `-1` (already clean, because the applicability validation ran first). `notNull` is baked from `@Attribute.notNull`.

### DATABASE-HANDLER-META-4 — referenceTable is the target entity's logical table name, or a (String) null cast for a non-reference
- **kind:** req
- **depends:** DATABASE-HANDLER-META-1, DATABASE-HANDLER-NAMING-3, DATABASE-HANDLER-DONOR-9

For a referencing attribute the target's logical table name comes from a read-only `Context.neighbor(targetQName)` lookup, safe because codegen runs only after the references validation confirmed the target carries `@Table`; a self-reference bakes the entity's own table name. The target's name follows DATABASE-HANDLER-NAMING-3. For a donor attribute carrying `referencesParameter` the target is the class the entity binds to the parameter (DATABASE-HANDLER-DONOR-9), and the same rules apply, a binding to the entity itself included.

### DATABASE-HANDLER-META-5 — The null cast is load-bearing: a bare null literal would report the Object descriptor and mismatch the AttributeMeta constructor
- **kind:** info
- **depends:** DATABASE-HANDLER-META-4, BYTECODE-CREATION-1, DATABASE-HANDLER-ENUM-9

The write side derives a constructor descriptor from the argument expression types (BYTECODE-CREATION-1), and a bare `null` reports `java.lang.Object`, which produces a `NoSuchMethodError` at run time. The same `(Class) null` cast serves `enumClass` for a non-`ENUM` attribute (DATABASE-HANDLER-ENUM-9).

### DATABASE-HANDLER-META-6 — Lists are baked through GeneratedSupport.listOf and an empty index list as a sized empty array
- **kind:** req
- **depends:** DATABASE-HANDLER-SUPPORT-1

`AttributeMeta`, `IndexMeta` and `@Index.columns` lists are `GeneratedSupport.listOf(new X[]{...})`, never `Arrays.asList` or `List.of`. The attribute list always carries at least the implicit version column; an empty index list is `new IndexMeta[0]` (an empty initializer list is not legal).

### DATABASE-HANDLER-META-7 — The baked attribute order is donor chain top-down, own attributes, version, created_at, updated_at, external_id
- **kind:** req
- **depends:** DATABASE-HANDLER-META-1, DATABASE-HANDLER-INDEXES-1

The donor chain's contribution comes first (the topmost donor's attributes first), then the entity's own, then `version` unconditionally, then `created_at`, `updated_at` and `external_id` when their effective flags are set. The index order is the donor chain's indexes, then the entity's own, deduplicated by definition, then the `external_id` unique index last (DATABASE-HANDLER-INDEXES-1).
