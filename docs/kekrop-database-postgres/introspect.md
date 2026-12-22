### DATABASE-POSTGRES-INTROSPECT-1 — introspect reads the ordinary tables of current_schema() from pg_catalog and never from information_schema
- **kind:** req

The introspection lists the relations with `relkind = 'r'` in the namespace `current_schema()` and reads their columns, primary key, indexes and foreign keys from `pg_catalog`. `information_schema` is never used: it has no indexes at all and no partial-index predicates. It is the reverse (physical to logical) read.

### DATABASE-POSTGRES-INTROSPECT-2 — Only tables whose physical name starts with the configured prefix, compared case-insensitively, are reported
- **kind:** req

The test is `physicalName.regionMatches(true, 0, prefix, 0, prefix.length())`: per-character and case-insensitive over the unfolded strings. A prefix configured with uppercase letters therefore still matches the folded lower-case table name, and the framework's own table is found on every later `open(...)`.

### DATABASE-POSTGRES-INTROSPECT-3 — The logical name is the physical name without the prefix, in the database's own casing, and the physical name is kept
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-2, DATABASE-CORE-RECONCILE-19

Each result is an `ActualTable` carrying the physical name, a `TableMeta` with the stripped logical name and `SchemaMode.MANAGED`, the attributes, the id column state, the unmappable columns, the indexes and the foreign keys. A referenced table named by a foreign key is stripped of the prefix the same way. The returned logical name is not normalized (case-insensitive comparison requires none, DATABASE-CORE-RECONCILE-19).

### DATABASE-POSTGRES-INTROSPECT-4 — The prefix comparison uses regionMatches because folding both sides can change the code-unit count and mis-strip
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-19

PostgreSQL folds unquoted identifiers to lower case, but `tableNamePrefix` is `KekropDatabaseConfig.tableNamePrefix()` exactly as configured, and neither the config nor its loader requires lower case. An unmatched prefix means the table is never found, `SchemaReconciler` plans a `CreateTable` for an existing table, and every `open(...)` after the first fails with "relation already exists", the non-convergence DATABASE-CORE-RECONCILE-19 exists to rule out. Folding both sides with `toLowerCase(Locale.ROOT)` and slicing by the original prefix length could diverge in width (for example `İ` folds to two code units); `regionMatches` never folds, so the cut width always equals the match width.

### DATABASE-POSTGRES-INTROSPECT-5 — Column types are decoded from atttypmod: varchar length minus 4, numeric precision and a signed scale
- **kind:** req

A `varchar`'s length is `atttypmod - 4`. A `numeric`'s precision is `((typmod - 4) >> 16) & 0xFFFF` and its scale is `(((typmod - 4) & 0x7FF) ^ 1024) - 1024`, sign-extended from the low 11 bits. PostgreSQL 15 and later allow a negative scale (`numeric(5,-2)`), which an unsigned mask would report as the garbage value 2046.

### DATABASE-POSTGRES-INTROSPECT-6 — The reverse type mapping is the strict inverse of the DDL mapping
- **kind:** req

`varchar(n)` reports `STRING` with length `n`, `text` reports `TEXT`, `int4` reports `INT`, `int8` reports `LONG`, `bool` reports `BOOL`, `numeric(p,s)` reports `DECIMAL` with precision and scale, `date` reports `DATE`, `timestamptz` reports `TIMESTAMP`, `jsonb` reports `JSONB`, `uuid` reports `UUID` and `bytea` reports `BYTES` with no length. Each mapped column keeps its `NOT NULL` state and reports no reference table.

### DATABASE-POSTGRES-INTROSPECT-7 — A physical type outside the mapping is reported in unmappableColumns and never guessed
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-6

An unbounded `varchar` (typmod `-1`), a bare `numeric` (typmod `-1`), a zone-less `timestamp` and any other type name put the column name in `ActualTable.unmappableColumns()` and in no attribute list. A `uuid` column is mapped (DATABASE-POSTGRES-INTROSPECT-6) and is never reported there.

### DATABASE-POSTGRES-INTROSPECT-8 — The id column is judged separately and never reported as an attribute or as unmappable
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-9

A column named exactly `id` is excluded from the attributes and from `unmappableColumns()`. An id-only table therefore reports empty attributes and no unmappable columns.

### DATABASE-POSTGRES-INTROSPECT-9 — The id column state is OK for a single-column bigint ALWAYS identity primary key named id, MISSING without an id column, MALFORMED otherwise
- **kind:** req
- **depends:** DATABASE-CORE-OPERATION-6, DATABASE-CORE-RECONCILE-11, DATABASE-CORE-RECONCILE-21

`OK` requires the type `int8`, identity `ALWAYS` (`attidentity = 'a'`, never `'d'` for `BY DEFAULT`), and a primary key of exactly one column, `id`. `MISSING` is no column named `id`. Everything else is `MALFORMED`: a wrong type, a column that is not the primary key, `BY DEFAULT` identity, or a composite primary key that includes `id`.

### DATABASE-POSTGRES-INTROSPECT-10 — A varchar column always reads back as STRING with no enum class, because the database cannot say it was declared ENUM
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-7, DATABASE-CORE-RECONCILE-22

Introspection is deliberately not taught an inverse `varchar` to `ENUM` mapping: the rendered DDL of `ENUM` is identical to `STRING`'s. The `AttributeMeta` enum-class carrier is `null` on this path. Reconciling a desired `ENUM` column against the introspected `STRING` one, so that the two compare as the same physical column and never as a type mismatch that would drop and recreate the column on every startup, is `SchemaReconciler`'s job in `kekrop-database-core`, not the reverse mapping's.

### DATABASE-POSTGRES-INTROSPECT-11 — A single-column foreign key reports its column and the referenced table with the prefix stripped
- **kind:** req

The result is a `NamedForeignKey` of the constraint name, the referencing column and the logical referenced table name; a foreign-key column that also carries its own unique index reports both independently.

### DATABASE-POSTGRES-INTROSPECT-12 — A plain or unique index reports its key columns in order, its unique flag and its nullsNotDistinct flag, and never the primary key's own index
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-9, DATABASE-POSTGRES-INTROSPECT-18, DATABASE-POSTGRES-UNMATCHABLE-6

The primary key's backing index belongs to the id column state alone (DATABASE-POSTGRES-INTROSPECT-9), never to `ActualTable.indexes()`. A B-tree index whose `pg_index.indnullsnotdistinct` is true reports `nullsNotDistinct = true`, and every other index reports `false`; the flag is a modelled property and adds no unmatchable marker (DATABASE-POSTGRES-UNMATCHABLE-6). The method and operator class of an index are read back by DATABASE-POSTGRES-INTROSPECT-18.

### DATABASE-POSTGRES-INTROSPECT-18 — An index reports its access method as BTREE or GIN and its GIN operator class, and an explicit jsonb_ops equals the default
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-12, DATABASE-ANNOTATION-18, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-UNMATCHABLE-9, DATABASE-POSTGRES-INTROSPECT-19

The access method is read from `pg_am` through the index's `relam`: `btree` reports `BTREE` and `gin` reports `GIN`. A `GIN` index whose key columns are all `jsonb` and all use one operator class reads that class from `pg_opclass` through `indclass`: `jsonb_path_ops` reports `JSONB_PATH_OPS`, and `jsonb_ops` reports `JSONB_OPS`, whether written explicitly or defaulted, and neither adds a marker. A `BTREE` index reports `JSONB_OPS`, the default. A `GIN` index over text columns reads by DATABASE-POSTGRES-INTROSPECT-19. An unchanged `GIN` index therefore equals its model definition and a second reconciliation plans nothing. Any other existing index (another access method such as `gist`, `hash` or `brin`, a `GIN` index outside those two shapes, or a non-default operator class on a `BTREE` index) is read with its unmatchable markers (DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-UNMATCHABLE-9), never equals a model index, and is handled like any other unmatched index.

### DATABASE-POSTGRES-INTROSPECT-13 — An index where reads back as empty without a predicate, as the comment when a predicate and a comment exist, and as the normalized pg_get_expr text otherwise
- **kind:** req

`""` when the index has no predicate (`indpred` is checked first, so a comment on a plain index is ignored entirely); the `COMMENT ON INDEX` text when both a predicate and a comment exist; the normalized `pg_get_expr` text when a predicate exists without a comment, a foreign index.

### DATABASE-POSTGRES-INTROSPECT-14 — The comment round trip exists because PostgreSQL normalizes a stored predicate, and a foreign index self-heals in one recreate
- **kind:** info

Read-back text never equals authored text, so a definition-compared partial index would be dropped and recreated on every open. A foreign index's honest mismatch converges after one recreate, once the comment exists.

### DATABASE-POSTGRES-INTROSPECT-15 — The NULLS NOT DISTINCT flag is read defensively through a pg_attribute existence check, once per introspect call
- **kind:** info
- **depends:** DATABASE-POSTGRES-INTROSPECT-12

`pg_index.indnullsnotdistinct` exists only on PostgreSQL 15 and later, so the dialect checks the catalog attribute rather than a server version and substitutes a literal `false` in the index query when the column is absent; it never breaks on an older server. The value read is the flag an index reports (DATABASE-POSTGRES-INTROSPECT-12). The check runs once per `introspect()` call, not once per index or table.

### DATABASE-POSTGRES-INTROSPECT-16 — An index owned by a primary-key, UNIQUE or EXCLUDE constraint is never reported
- **kind:** req

The index query excludes an index for which a `pg_constraint` entry with `contype IN ('p', 'u', 'x')` and `conindid` equal to the index and `conrelid` equal to the table exists. A foreign-key constraint (`contype = 'f'`) does not hide an index: its `conindid` names an index on the referenced table that it merely uses, so an ordinary index that a foreign key from another table references is still reported; hiding it would make `SchemaReconciler` replan the same `CreateIndex` on every `open(...)`, failing "already exists" forever.

### DATABASE-POSTGRES-INTROSPECT-17 — A constraint-backed index is foreign by definition, and its accepted consequences are a left-alone constraint and a possible name collision
- **kind:** info

The framework never creates constraints, and reporting such an index would produce an unexecutable `DROP INDEX` (PostgreSQL requires `ALTER TABLE ... DROP CONSTRAINT`). Accepted: the foreign constraint itself is left alone, a deliberate carve-out from the drop-foreign default; and a model index whose name collides fails fast on `CREATE INDEX` ("already exists"), a collision the user who hand-modified the database owns.

### DATABASE-POSTGRES-INTROSPECT-19 — A gin index over text and varchar columns that all use gin_trgm_ops reads as GIN with TRGM_OPS and no marker
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-18, DATABASE-ANNOTATION-18, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-UNMATCHABLE-9

A `gin` index whose key columns are all of physical type `text` or `varchar` and all use the operator class `gin_trgm_ops`, read from `pg_opclass` through `indclass`, reports `GIN` and `TRGM_OPS` and adds no unmatchable marker, so it equals its model definition and a second reconciliation plans nothing. A `gin` index mixing `jsonb` and text key columns, or over text columns with another operator class, is outside the modelled shapes and carries the markers.
