### DATABASE-ANNOTATION-1 — Every structural annotation has CLASS retention
- **kind:** req

`@Table`, `@TableSuperclass`, `@Attribute`, `@Index`, `@BeforeInsert`, `@BeforeUpdate` and `@BeforeDelete` are all `@Retention(CLASS)`: they are never visible at runtime through reflection.

### DATABASE-ANNOTATION-2 — The runtime never reads these annotations, so a second interpreter of the rules cannot exist
- **kind:** info
- **depends:** DATABASE-ANNOTATION-1

The handler normalizes every annotation once at build time and bakes a metadata passport and an entity registry into generated code. The naming and default rules therefore have a single interpretation point, structurally impossible to duplicate at runtime rather than merely disallowed. Passport and registry mechanics belong to the core and handler modules.

### DATABASE-ANNOTATION-3 — Each annotation targets exactly its program element, and @Index only nests inside indexes
- **kind:** req
- **depends:** DATABASE-ANNOTATION-1

`@Table` and `@TableSuperclass` target `TYPE`; `@Attribute` targets `FIELD`; the three hooks target `METHOD`. `@Index` has `@Target({})`: it compiles only as an element of `@Table.indexes()` or `@TableSuperclass.indexes()` and cannot be placed on any declaration.

### DATABASE-ANNOTATION-4 — @Table declares name, schemaMode, indexes and the three framework-column flags with fixed defaults
- **kind:** req
- **depends:** DATABASE-SCHEMAMODE-1

`@Table` has exactly the members `name` (default `""`, meaning derive), `schemaMode` (default `MANAGED`), `indexes` (default `{}`), `createdAt`, `updatedAt` and `externalId` (each default `false`).

### DATABASE-ANNOTATION-5 — @Attribute declares name, a mandatory type, parameters, notNull, references, referencesParameter and collation with fixed defaults
- **kind:** req
- **depends:** DATABASE-TYPE-1, DATABASE-COLLATION-1

`@Attribute` has exactly the members `name` (default `""`, meaning derive), `type` (a `ColumnType`, no default), `length`, `precision` and `scale` (each `int`, default `-1` meaning not specified), `notNull` (default `false`), `references` (a class, default `void.class` meaning not a reference), `referencesParameter` (a `String`, default `""` meaning not a parameter reference) and `collation` (a `String`, default `""` meaning none, DATABASE-COLLATION-1). An `@Attribute` that leaves `referencesParameter` or `collation` at its default keeps its meaning, DDL, physical names and reconciliation unchanged.

### DATABASE-ANNOTATION-6 — @Index declares mandatory columns, unique, where, method, operatorClass and nullsNotDistinct with fixed defaults
- **kind:** req
- **depends:** DATABASE-ANNOTATION-18, DATABASE-ANNOTATION-19

`@Index` has exactly the members `columns` (a `String[]` of logical attribute names, mandatory), `unique` (default `false`), `where` (default `""`, meaning no predicate), `method` (an `IndexMethod`, default `BTREE`), `operatorClass` (a `GinOperatorClass`, default `JSONB_OPS`) and `nullsNotDistinct` (a `boolean`, default `false`, DATABASE-ANNOTATION-19). It has no `name` member. An `@Index` that sets none of `method`, `operatorClass` and `nullsNotDistinct` declares a plain B-tree index whose NULLs, when unique, are distinct. A `GIN` index over `STRING` or `TEXT` columns states `operatorClass = TRGM_OPS` explicitly; the default `JSONB_OPS` stands for a `GIN` index over `JSONB` columns.

### DATABASE-ANNOTATION-7 — @Table and @TableSuperclass carry the @KekropTrigger meta-annotation
- **kind:** req
- **depends:** API-TRIGGER-6, FRAMEWORK-MATCHING-9

Both annotation types are marked `@KekropTrigger`, the single explicit opt-in that lets the engine's forgotten-handler-dependency diagnostic (FRAMEWORK-MATCHING-9) recognize them as build-time codegen triggers, the same mechanism `@Loggable` uses. `@Attribute`, `@Index` and the hooks are not triggers.

### DATABASE-ANNOTATION-8 — Table and column names default to snake_case and the table-name prefix is runtime configuration
- **kind:** info

An empty `name` means the table name is the snake_case of the entity class's simple name and the column name is the snake_case of the field's name; an explicit value overrides the derivation. The table-name prefix is core runtime configuration applied to every table name, derived and explicit, never an annotation member, so annotations stay portable across deployments.

### DATABASE-ANNOTATION-9 — Only fields annotated with @Attribute are persisted
- **kind:** info

A `@Table` entity's persisted columns are exactly those declared with `@Attribute`, collected from the entity class and from every `@TableSuperclass` donor up the chain, base-first. An un-annotated field is invisible to the framework: explicit persistence, no auto-mapping, no `@Transient`-style opt-out.

### DATABASE-ANNOTATION-10 — There is no @Id annotation and an attribute named id is a build error
- **kind:** info
- **depends:** DATABASE-TYPE-14, DATABASE-HANDLER-VALIDATION-3

The surrogate `LONG` id is implicit and framework-owned (DATABASE-TYPE-14). A user-declared `@Attribute` named `id` is rejected by `kekrop-database-handler` at build time. The id accessor surface is `KekropEntity.id()`.

### DATABASE-ANNOTATION-11 — A reference names a @Table class, needs a LONG attribute and has no string-based form
- **kind:** info
- **depends:** DATABASE-TYPE-14

`@Attribute.references = Entity.class`: the target class must itself be `@Table`-annotated, the referencing attribute's `type` must be `LONG`, and the value is read through the Class-File API as a class constant (no classloading), consistent with the structural-annotation invariant. There is no string-based table reference; external tables go through the raw lane.

### DATABASE-ANNOTATION-12 — The annotation-level build errors are reported addressed and complete by the handler
- **kind:** info
- **depends:** DATABASE-TYPE-13, DATABASE-HANDLER-VALIDATION-1, DATABASE-HANDLER-VALIDATION-3, DATABASE-HANDLER-VALIDATION-5, DATABASE-HANDLER-VALIDATION-7, DATABASE-HANDLER-VALIDATION-9, DATABASE-HANDLER-HIERARCHY-1, DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-10, DATABASE-HANDLER-INDEXES-13, DATABASE-HANDLER-INDEXES-15, DATABASE-HANDLER-INDEXES-16

Each of these fails the build, with the reporting rules of DATABASE-TYPE-13: a primitive entity field; an inapplicable type parameter; an attribute named `id`; `references` on a non-`LONG` attribute or on a non-entity class; `@Index.columns` naming a non-existent attribute; a `GIN` `@Index` with a `JSONB` operator class over a non-`JSONB` column (DATABASE-HANDLER-INDEXES-8), a `GIN` `@Index` with `TRGM_OPS` over a column that is neither `STRING` nor `TEXT` (DATABASE-HANDLER-INDEXES-13); a unique `GIN` `@Index` (DATABASE-HANDLER-INDEXES-9); `JSONB_PATH_OPS` or `TRGM_OPS` on a `BTREE` `@Index` (DATABASE-HANDLER-INDEXES-10); `nullsNotDistinct` without `unique` (DATABASE-HANDLER-INDEXES-15); `nullsNotDistinct` on a `GIN` `@Index` (DATABASE-HANDLER-INDEXES-16); an entity class that does not implement `KekropEntity`, directly or transitively. The checks are `kekrop-database-handler`'s; the annotations carry only raw member values.

### DATABASE-ANNOTATION-13 — @Index.where is the only raw SQL accepted in an annotation
- **kind:** info

`where` is an opaque, knowingly dialect-specific DDL predicate for a partial index, the raw lane of DDL. It is a compile-time constant authored by the developer, so no runtime input ever reaches it and queries stay bind-parameter-only; the framework never parses, translates or compares its text, and the portability of that text is the user's responsibility, as for raw-lane SQL.

### DATABASE-ANNOTATION-14 — An index has no name and reconciliation compares it by its definition
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-6

Identity is `(columns, unique, where, method, operatorClass, nullsNotDistinct)`, so a change of `method`, of `operatorClass` or of `nullsNotDistinct` is a definition change like any other; an explicit `JSONB_OPS` and the default are the same definition, and so are an explicit `nullsNotDistinct = false` and the default. The physical index name is chosen deterministically on the dialect side. A definition change is a drop of the old, now-unmatched index and a creation of the new one; this is not data loss since an index carries no data, consistent with the exact-match-always index policy of `MANAGED`. The exact rule is DATABASE-CORE-RECONCILE-6.

### DATABASE-ANNOTATION-15 — The framework has no hidden-attribute mechanism, so entities are always full rows
- **kind:** info

No `hidden` attribute exists at any level, and entities are always full rows. Why: every hidden-column semantics either recreates the partially-loaded-entity trap (a read path that skips a column plus the full-row `save()` silently clobbers it) or plants a decoy field that `save()` silently ignores.

### DATABASE-ANNOTATION-16 — Sensitive data, heavy data and point reads are solved by modeling and the raw lane
- **kind:** info
- **depends:** DATABASE-ANNOTATION-15

Sensitive data (password hashes, tokens) goes to a separate 1:1 entity in its own table; heavy data (blobs, large JSON) likewise to a side table so listings stay narrow; point reads and writes of individual columns use the raw lane (`query`/`KekropRow`, `execute`), a projection lane whose partial selection returns rows, never a live entity. Entities are therefore always full rows by construction.

### DATABASE-ANNOTATION-17 — A column maintained outside the framework has workarounds but no dedicated mechanism
- **kind:** info
- **depends:** DATABASE-ANNOTATION-15

The one residual case a side table does not cover is a column on a `MANAGED` table maintained by an external process (for example a trigger-fed full-text column). There is no dedicated mechanism for it; the workarounds are `schema-drop-orphans=false`, `MANUAL` mode, or a side table.

### DATABASE-ANNOTATION-18 — IndexMethod and GinOperatorClass are top-level enums in org.kekrop.database with a closed set of constants
- **kind:** req
- **depends:** DATABASE-ANNOTATION-6

`IndexMethod` declares exactly `BTREE` and `GIN`; `GinOperatorClass` declares exactly `JSONB_OPS`, `JSONB_PATH_OPS` and `TRGM_OPS`; `TRGM_OPS` is the PostgreSQL operator class `gin_trgm_ops` of a trigram index for substring search over `STRING` and `TEXT` columns, and the other two are the `JSONB` classes. The system supports no other index method (such as `GIST`, `HASH` or `BRIN`) and no other operator class. `operatorClass` takes effect only on a `GIN` index.

### DATABASE-ANNOTATION-19 — A unique index with nullsNotDistinct treats rows equal in every indexed column, NULLs included, as duplicates
- **kind:** req
- **depends:** DATABASE-ANNOTATION-6, DATABASE-ANNOTATION-18, DATABASE-CORE-CRUD-13

In a plain unique index two NULLs are distinct, so any number of rows with a NULL in an indexed column coexist. With `nullsNotDistinct = true` two NULLs are equal and the database refuses a second row equal to an existing one in every indexed column; the save surfaces it as any other unique violation, a `KekropDatabaseException` wrapping the JDBC failure (DATABASE-CORE-CRUD-13). The flag is legal only together with `unique = true` and only on a `BTREE` index (`nullsNotDistinct = true` on a `GIN` index is a build error); it needs PostgreSQL 15 or later, and the framework supports only PostgreSQL 18.

### DATABASE-ANNOTATION-20 — referencesParameter on a donor attribute names a type parameter whose binding in each @Table subclass is the reference target
- **kind:** info
- **depends:** DATABASE-ANNOTATION-5, DATABASE-ANNOTATION-11, DATABASE-INHERITANCE-13, DATABASE-HANDLER-VALIDATION-19, DATABASE-HANDLER-VALIDATION-20, DATABASE-HANDLER-VALIDATION-21

`@Attribute.referencesParameter = "E"` on an attribute of a generic `@TableSuperclass` names a type parameter declared by that donor; every `@Table` class below the donor binds it in its `extends` clause (`RaceName extends NameBase<RaceEntry>`), and the attribute becomes a foreign key to the bound class's table. It is the per-subclass counterpart of `references`: the attribute must be `LONG`, the value is a plain string (no classloading), and the two members are never set together. A reference to the subclass itself is the same mechanism (`EntryBase<S extends EntryBase<S>>`, `RaceEntry extends EntryBase<RaceEntry>`). The member is meaningful only on a donor attribute.

### DATABASE-ANNOTATION-21 — referencesParameter is a string, so a wrong name is a build error and never a compile error
- **kind:** info
- **depends:** DATABASE-ANNOTATION-20, DATABASE-HANDLER-VALIDATION-19

A type parameter has no class literal, so the member cannot be a `Class`; the only annotation-member type that can name it is a `String`. javac therefore cannot check the name: a misspelt name, a name the donor does not declare, a name of another class's parameter and a use together with `references` are all caught only at the donor's build (DATABASE-HANDLER-VALIDATION-19). This is not the string-based table reference the framework does not have: the string names a type parameter and never a table or a class.
