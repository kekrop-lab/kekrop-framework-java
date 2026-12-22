### DATABASE-HANDLER-INDEXES-1 — A donor's declared indexes are materialized on each subclass table, merged with the entity's own and deduplicated by definition
- **kind:** req
- **depends:** DATABASE-INHERITANCE-8

A `@TableSuperclass` donor gains its own `indexes()` (the shape of `@Table#indexes()`), and every `@Index` it declares becomes an index of each `@Table` subclass's own table, with no shared index and no cross-table object. The effective set is the union of the donor chain's and the entity's own, donor chain first and the entity's own after, in declaration order, deduplicated by definition (`columns`, `unique`, `where`, method, operator class, `nullsNotDistinct`): a re-declared identical index yields one `IndexMeta`; a unique and a non-unique index over the same columns do not collapse, nor do two indexes differing only in method, operator class or `nullsNotDistinct`, and the `where` text takes part in identity.

### DATABASE-HANDLER-INDEXES-2 — A donor's own @Index columns are validated at that donor's build against that donor's own visible chain
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-1, DATABASE-INHERITANCE-9, DATABASE-HANDLER-INDEXES-12

A donor's `indexes()` naming a column absent from its own `@Attribute` fields and its ancestor donors' fails the build at that donor's dispatch (`this donor` in the message); never against a subclass's fields, so a donor cannot name a column that only one subclass happens to have. It is validated once there, never again at a downstream entity's build. The index method and `nullsNotDistinct` rules are validated at the same point (DATABASE-HANDLER-INDEXES-12).

### DATABASE-HANDLER-INDEXES-3 — An entity's @Index may name a donor-contributed column, by explicit name or snake_case default, and still fails for a column absent from the whole chain
- **kind:** req
- **depends:** DATABASE-HANDLER-VALIDATION-9

The existence check runs after the donor chain has been collected, against the visible logical names (the entity's own and every ancestor donor's), one hop and two hops away, including an index spanning a shadowed donor column and the entity's own. Naming the Java field instead of the overriding `name()` fails with the widened message `matches no @Attribute visible in this entity's @TableSuperclass chain`.

### DATABASE-HANDLER-INDEXES-4 — Materializing an index on every subclass table is safe because @Index carries no name
- **kind:** info
- **depends:** DATABASE-HANDLER-INDEXES-1

Reconciliation compares an index by its definition, so a copy on every subclass's own table cannot collide with another copy of the same definition on a different table.

### DATABASE-HANDLER-INDEXES-7 — Two unrelated entities sharing one donor each get their own copy of its index
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-1

Both a two-level and a three-level subclass (through an intermediate donor declaring no index) receive the grandparent donor's index in their baked `TableMeta`.

### DATABASE-HANDLER-INDEXES-8 — A GIN index with a JSONB operator class over a column that is not JSONB is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12, DATABASE-HANDLER-VALIDATION-9, DATABASE-TYPE-15

An `@Index` with `method = GIN` and `operatorClass` `JSONB_OPS` (explicit or default) or `JSONB_PATH_OPS` whose `columns` are not all of logical type `JSONB` is a violation addressed by the entity or donor class, the index columns, the offending column and its logical type, reported in the same complete pass as every other violation. A column that matches no attribute is reported only by the existence rule of DATABASE-HANDLER-VALIDATION-9, never twice.

### DATABASE-HANDLER-INDEXES-9 — A unique GIN index is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12

An `@Index` with `method = GIN` and `unique = true` is a violation addressed by the entity or donor class and the index columns, because PostgreSQL GIN does not support uniqueness. It is reported in the same complete pass as every other violation, independently of the column types and the operator class.

### DATABASE-HANDLER-INDEXES-10 — JSONB_PATH_OPS or TRGM_OPS on a BTREE index is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12, DATABASE-ANNOTATION-18

An `@Index` with `method = BTREE` (explicit or default) and `operatorClass` `JSONB_PATH_OPS` or `TRGM_OPS` is a violation addressed by the entity or donor class and the index columns, reported in the same complete pass as every other violation. A `BTREE` index with the default `JSONB_OPS` is valid and means no operator class.

### DATABASE-HANDLER-INDEXES-11 — A valid GIN index, with a where predicate or any operator class, builds and carries its method and operator class into the baked metadata
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-10, DATABASE-HANDLER-INDEXES-13

A non-unique `GIN` index over `JSONB` columns builds with `JSONB_OPS` and with `JSONB_PATH_OPS`; a non-unique `GIN` index with `TRGM_OPS` over `STRING` columns and over `TEXT` columns builds too; each builds with or without a `where` predicate (a partial GIN index). The baked metadata of the index carries its method and operator class; an index that sets neither carries `BTREE` and `JSONB_OPS`.

### DATABASE-HANDLER-INDEXES-12 — A donor's own indexes obey the same method rules, validated once at the donor's build against the donor's own visible chain
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-2, DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-10, DATABASE-HANDLER-INDEXES-13, DATABASE-HANDLER-INDEXES-14, DATABASE-HANDLER-INDEXES-15, DATABASE-HANDLER-INDEXES-16

The rules of DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-10, DATABASE-HANDLER-INDEXES-13, DATABASE-HANDLER-INDEXES-15 and DATABASE-HANDLER-INDEXES-16, and the building of a unique `BTREE` index with `nullsNotDistinct` (DATABASE-HANDLER-INDEXES-14), apply to a `@TableSuperclass` donor's `indexes()` at that donor's dispatch (`this donor` in the message), resolving a column's logical type against the donor's own `@Attribute` fields and its ancestor donors', never a subclass's. They are not repeated at a downstream entity's build.

### DATABASE-HANDLER-INDEXES-13 — A GIN index with TRGM_OPS over a column that is neither STRING nor TEXT is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12, DATABASE-ANNOTATION-18, DATABASE-HANDLER-VALIDATION-9

An `@Index` with `method = GIN` and `operatorClass = TRGM_OPS` whose `columns` are not all of logical type `STRING` or `TEXT` (a `JSONB`, `LONG` or `ENUM` column, for example) is a violation addressed by the entity or donor class, the index columns, the offending column and its logical type, reported in the same complete pass as every other violation. A column that matches no attribute is reported only by the existence rule of DATABASE-HANDLER-VALIDATION-9, never twice.

### DATABASE-HANDLER-INDEXES-14 — A unique BTREE index with nullsNotDistinct builds and carries the flag into the baked metadata, for an entity and for a donor
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-1, DATABASE-ANNOTATION-19, DATABASE-CORE-METADATA-13

An `@Index` with `unique = true` and `nullsNotDistinct = true` on a `BTREE` index builds, with or without a `where` predicate. The baked `IndexMeta` carries the flag, and a `@TableSuperclass` donor's `indexes()` entry carries it onto each subclass table like any other member (DATABASE-HANDLER-INDEXES-1). An index that does not set the flag carries `false`.

### DATABASE-HANDLER-INDEXES-15 — nullsNotDistinct without unique is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12

An `@Index` with `nullsNotDistinct = true` and `unique = false` is a violation addressed by the entity or donor class and the index columns, because `NULLS NOT DISTINCT` is defined only for a unique index. It is reported in the same complete pass as every other violation, independently of the method and of the column types.

### DATABASE-HANDLER-INDEXES-16 — nullsNotDistinct on a GIN index is a build error
- **kind:** req
- **depends:** DATABASE-ANNOTATION-12, DATABASE-HANDLER-INDEXES-9

An `@Index` with `method = GIN` and `nullsNotDistinct = true` is a violation addressed by the entity or donor class and the index columns, because PostgreSQL GIN supports neither uniqueness nor `NULLS NOT DISTINCT`. It is reported in the same complete pass as every other violation, independently of the other rules, so a unique `GIN` index with the flag is reported once by DATABASE-HANDLER-INDEXES-9 and once by this rule.

### DATABASE-HANDLER-INDEXES-17 — A trigram index must state both method GIN and operatorClass TRGM_OPS, and the handler infers neither
- **kind:** info
- **depends:** DATABASE-HANDLER-INDEXES-10, DATABASE-HANDLER-INDEXES-13

`@Index` defaults are `method = BTREE` and `operatorClass = JSONB_OPS`, and the handler never derives one member from the other or from the column types. `TRGM_OPS` without `method = GIN` is the violation of DATABASE-HANDLER-INDEXES-10, and `method = GIN` over `STRING` or `TEXT` columns without `operatorClass = TRGM_OPS` is a violation, since the default `JSONB_OPS` needs `JSONB` columns.

### DATABASE-HANDLER-INDEXES-18 — An index over a UUID column builds as a plain or unique BTREE index, and a GIN index over it is refused by the existing GIN rules
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-13, DATABASE-TYPE-18

A `BTREE` `@Index` over a `UUID` column, plain or unique, builds for an entity and for a donor like one over any other column type. A `GIN` index over a `UUID` column needs no rule of its own: `JSONB_OPS` and `JSONB_PATH_OPS` fail by DATABASE-HANDLER-INDEXES-8, `TRGM_OPS` by DATABASE-HANDLER-INDEXES-13, and a unique `GIN` index by DATABASE-HANDLER-INDEXES-9.

### DATABASE-HANDLER-INDEXES-19 — An @Index over a BYTES column, plain or unique and of any method, is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-INDEXES-2, DATABASE-HANDLER-VALIDATION-9, DATABASE-TYPE-21, DATABASE-HANDLER-REPORTING-2

An `@Index` whose `columns` include an attribute of logical type `BYTES` is a violation addressed by the entity or donor class, the index columns and the offending attribute, reported in the same complete pass as every other violation; a unique index is refused by the same rule, so a `BYTES` attribute has no uniqueness. A column that matches no attribute is reported only by the existence rule of DATABASE-HANDLER-VALIDATION-9, and a donor's index is judged at the donor's own build against the donor's own visible chain (DATABASE-HANDLER-INDEXES-2).
