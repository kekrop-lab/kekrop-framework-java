### DATABASE-POSTGRES-UNMATCHABLE-1 — An object the neutral model cannot represent is reported so that it never matches any model-built definition
- **kind:** info

The exact-match reconciliation policy therefore drops such an object once, and the diff converges; none of these objects carries data. The unmatchable form is an extra element in the column slot of the reported definition, which no legitimately buildable model index or foreign key can produce.

### DATABASE-POSTGRES-UNMATCHABLE-2 — An expression-key index reports the expression text in the key column slot
- **kind:** req

`pg_get_indexdef` returns the expression text for an expression key, so the same call naturally yields the unmatchable definition with no separate expression-detection branch.

### DATABASE-POSTGRES-UNMATCHABLE-3 — A multi-column foreign key reports its referencing columns joined with a comma in the single column slot
- **kind:** req

`NamedForeignKey.column()` is one `String` and cannot represent several columns, so the names are joined with `,` in the order of the constraint's key (`conkey` ordinal), which no single-column reference matches.

### DATABASE-POSTGRES-UNMATCHABLE-4 — An INCLUDE-carrying index reports its key columns and one trailing INCLUDE(...) marker element
- **kind:** req

Key columns are read with `indnkeyatts`, never `indnatts`. When `indnatts > indnkeyatts`, the include columns are folded into one trailing element `INCLUDE(a, b)` (comma and space joined), never plain list entries. A covering index `(a) INCLUDE (b)` therefore no longer reads as the composite `(a, b)` that could wrongly match a model composite index.

### DATABASE-POSTGRES-UNMATCHABLE-5 — A non-btree access method adds a trailing USING(amname) marker element, except a GIN index the model can represent
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-18, DATABASE-POSTGRES-INTROSPECT-19

The access method is `pg_am.amname` of the index's own `pg_class` row; any value other than `btree` (for example `hash` or `gist`) adds `USING(<amname>)` after all other elements. The exception is a `gin` index whose key columns are all `jsonb` and use one operator class, `jsonb_ops` or `jsonb_path_ops` (DATABASE-POSTGRES-INTROSPECT-18), or whose key columns are all `text` or `varchar` and use `gin_trgm_ops` (DATABASE-POSTGRES-INTROSPECT-19); any other `gin` index carries the marker.

### DATABASE-POSTGRES-UNMATCHABLE-6 — NULLS NOT DISTINCT is a modelled flag of a B-tree index and adds no marker element
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-12

The flag is index-wide and read from `pg_index.indnullsnotdistinct` (PostgreSQL 15 and later). On an otherwise representable B-tree index it is reported as the index's `nullsNotDistinct` flag (DATABASE-POSTGRES-INTROSPECT-12), so an unchanged flagged index equals its model definition and plans nothing, and no `NULLS NOT DISTINCT` element appears among the trailing markers. An index unmatchable for another reason keeps that reason's markers.

### DATABASE-POSTGRES-UNMATCHABLE-7 — A per-column modifier adds a trailing MODIFIERS(position:modifiers) element and leaves the key-column slot bare
- **kind:** req

`position` is the 0-based key position and `modifiers` are space-joined in the order `COLLATE(<name>)`, `OPCLASS(<name>)`, `DESC`, `NULLS FIRST`; a column with no modifier adds nothing. The key-column slot itself always stays the plain text `pg_get_indexdef` returned.

### DATABASE-POSTGRES-UNMATCHABLE-8 — A DESC column reports DESC and NULLS FIRST unless NULLS LAST is explicit, and an ASC NULLS FIRST column reports NULLS FIRST alone
- **kind:** req
- **depends:** DATABASE-POSTGRES-UNMATCHABLE-7

The ordering comes from the `pg_index.indoption` bits (`0x01` is `DESC`, `0x02` is `NULLS FIRST`); either bit set is an ordering the neutral model (plain ascending columns only) cannot express. `DESC` without a `NULLS` clause sets both bits; `DESC NULLS LAST` reports only `DESC`.

### DATABASE-POSTGRES-UNMATCHABLE-9 — A non-default operator class reports an OPCLASS(name) modifier
- **kind:** req
- **depends:** DATABASE-POSTGRES-UNMATCHABLE-7, DATABASE-POSTGRES-INTROSPECT-18, DATABASE-POSTGRES-INTROSPECT-19

The test is `pg_opclass.opcdefault = false` for the `indclass` entry in use: that flag already answers whether the class is the type's default, so no separate default-operator-class lookup is needed. `jsonb_path_ops` on a `gin` index the model can represent (DATABASE-POSTGRES-INTROSPECT-18) and `gin_trgm_ops` on one (DATABASE-POSTGRES-INTROSPECT-19) are modelled operator classes and add no marker.

### DATABASE-POSTGRES-UNMATCHABLE-10 — A non-default per-column collation reports a COLLATE(name) modifier and a default or non-collatable one reports none
- **kind:** req
- **depends:** DATABASE-POSTGRES-UNMATCHABLE-7, DATABASE-COLLATION-2

A modifier appears when `pg_index.indcollation` is non-zero and differs from the key column's own `pg_attribute.attcollation`; comparing the two oids directly already encodes "differs from the column's own collation". An index carrying its column's collation, whether the database default or the collation the column declares (DATABASE-COLLATION-2), reports no collation marker and matches its model definition. An index with a collation foreign to its column stays unmatchable. A zero entry (a non-collatable type such as an integer) never counts.

### DATABASE-POSTGRES-UNMATCHABLE-11 — The modifiers are a trailing marker and not a rewrite of the key slot because the dropped-column exclusion compares each slot whole
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-9, DATABASE-CORE-RECONCILE-20

`excludeTouchingDroppedColumns` and `touchesAnyDroppedColumn` (DATABASE-CORE-RECONCILE-20) compare each `columns()` element against a dropped column's bare name. A rewritten slot such as `"email DESC"` would stop equaling `"email"`, so a dropped modified column would no longer be excluded, would surface as an unmatched actual index, and (the plan puts column operations before index operations) would produce a `DropIndex` against an index PostgreSQL had already cascade-dropped with the column: an `IF EXISTS`-less `DROP INDEX` that fails and never lets the diff converge.

### DATABASE-POSTGRES-UNMATCHABLE-12 — Modifiers are detected from pg_catalog flags because pg_get_indexdef strips them and cannot see index-wide properties
- **kind:** info

The per-position `pg_get_indexdef(oid, i, true)` returns a bare column name whatever the sort order, operator class or collation, and no per-position call can see an index-wide `NULLS NOT DISTINCT` or a non-btree access method, so both are read from the catalog flags instead; an index-wide property left undetected would let a hand-made index falsely match a plain model index on the same columns. `indoption`, `indclass` and `indcollation` are `indnkeyatts`-long by construction (unlike `indkey`), so they line up one to one with the key columns.

### DATABASE-POSTGRES-UNMATCHABLE-13 — The collation marker deliberately over-fires on an expression key and this is intended
- **kind:** info

For an expression key (`indkey` entry `0`) the `pg_attribute` join finds no row, so the key column's own collation reads `0`; when the expression is collatable its `indcollation` is non-zero (the default collation, oid `100`), so an index gets a `MODIFIERS(<pos>:COLLATE(default))` marker even though the collation is the default. This is harmless: the expression-key index is already unmatchable, so the diff's convergence is unaffected and the marker adds only a redundant reason.
