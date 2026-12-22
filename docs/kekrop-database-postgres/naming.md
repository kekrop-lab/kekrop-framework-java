### DATABASE-POSTGRES-NAMING-1 — An index is named <table>_ix_<col1>_<col2>... with a _u suffix when unique
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-7, DATABASE-POSTGRES-NAMING-13, DATABASE-POSTGRES-NAMING-14, DATABASE-ANNOTATION-14, DATABASE-CORE-RECONCILE-6

The readable form is used only when none of the fingerprint conditions of DATABASE-POSTGRES-NAMING-3 to DATABASE-POSTGRES-NAMING-7, DATABASE-POSTGRES-NAMING-13 and DATABASE-POSTGRES-NAMING-14 holds. The name is deterministic from the definition: no random or sequential component.

### DATABASE-POSTGRES-NAMING-2 — A foreign-key constraint is named <table>_fk_<column>
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-8, DATABASE-POSTGRES-NAMING-9

The readable form is used only when neither condition of DATABASE-POSTGRES-NAMING-8 and DATABASE-POSTGRES-NAMING-9 holds.

### DATABASE-POSTGRES-NAMING-3 — An index with a where predicate always takes the fingerprint name
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1, DATABASE-ANNOTATION-14, DATABASE-CORE-RECONCILE-6

A predicate cannot be rendered inside a readable name, so the fingerprint replaces the readable tail whatever the other conditions.

### DATABASE-POSTGRES-NAMING-4 — An index whose table name contains _ix_ takes the fingerprint name
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1

`_ix_` is the join token the readable form inserts between the table and the columns, so a table that embeds it makes the split point ambiguous. The guard inspects only the table and is independent of every column guard.

### DATABASE-POSTGRES-NAMING-5 — An index with a column name containing an underscore takes the fingerprint name
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1

The column join separator is `_`, so an index on `("user_name")` and one on `("user", "name")` would both read `<table>_ix_user_name`. With no underscore in any column name, the joined form is provably unambiguous, since the separator never occurs inside an element.

### DATABASE-POSTGRES-NAMING-6 — An index with a column named u takes the fingerprint name, whether or not the index is unique
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1

The `_u` uniqueness suffix is another `_`-separated token, so unique `("a")` and non-unique `("a", "u")` would both read `<table>_ix_a_u`. Which side of a colliding pair is unique is not knowable locally, so the fingerprint is forced whenever a `u` column is present on either side, which closes the channel completely.

### DATABASE-POSTGRES-NAMING-7 — A readable index name longer than 63 UTF-8 bytes takes the fingerprint name, and exactly 63 bytes stays readable
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1

The length is measured in UTF-8 bytes, never in characters, because `@Table` and `@Attribute` names accept arbitrary strings and a non-ASCII character costs more than one byte. 63 bytes is PostgreSQL's identifier limit.

### DATABASE-POSTGRES-NAMING-8 — A foreign key whose table or column contains _fk_ takes the fingerprint name
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-2

Unlike the index scheme there is no separate underscore rule: plain snake_case table and column names are legal here, since a single `_fk_` join is unambiguous the way a single-column `_ix_` join is; only the literal separator token is dangerous.

### DATABASE-POSTGRES-NAMING-9 — A readable foreign-key name longer than 63 UTF-8 bytes takes the fingerprint name
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-2, DATABASE-POSTGRES-NAMING-7

Measured in UTF-8 bytes like DATABASE-POSTGRES-NAMING-7.

### DATABASE-POSTGRES-NAMING-10 — A fingerprint name always fits 63 bytes because only the readable table prefix is truncated, never mid-character
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-3

The name is `<truncated-table>_ix_<8-hex><suffix>` for an index and `<truncated-table>_fk_<8-hex>` for a foreign key; the table part is cut by whole code points exactly as far as needed, so a surrogate pair is never split into a lone surrogate (which would encode as an invalid `?`). The table still feeds the fingerprint unshortened, so truncation never changes determinism or uniqueness.

### DATABASE-POSTGRES-NAMING-11 — The fingerprint is the eight-hex String.hashCode of the full definition, stable across JVM runs
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-13, DATABASE-POSTGRES-NAMING-14

For a `BTREE` index the hashed text is `table|columns joined by ","|unique|where`, followed by `|nullsnotdistinct` when the flag is set (DATABASE-POSTGRES-NAMING-14) and unchanged when it is not; for a `GIN` index it is that text followed by `|gin|` and the operator class spelled as PostgreSQL names it, `jsonb_ops` or `jsonb_path_ops` (DATABASE-POSTGRES-NAMING-13); for a foreign key it is `table|column`; the result is formatted `%08x`. `String.hashCode()` is specified to be the same for the same character sequence (unlike `Object.hashCode()`), so two equal but distinct `IndexMeta` instances render the identical name.

### DATABASE-POSTGRES-NAMING-12 — Determinism and uniqueness beat readability when the readable form could collide
- **kind:** info
- **depends:** DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-9

Each guard of DATABASE-POSTGRES-NAMING-3 to DATABASE-POSTGRES-NAMING-9 exists because a colliding pair of different definitions would otherwise render one physical name, and a colliding name makes reconciliation fail or never converge. A name's readability is only a convenience.

### DATABASE-POSTGRES-NAMING-13 — A GIN index always takes the fingerprint name, so it never collides with a BTREE index over the same columns
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-11, DATABASE-POSTGRES-NAMING-14

The readable form carries neither the method nor the operator class, so a `GIN` index and a `BTREE` index over the same columns, or two `GIN` indexes differing in operator class, would render one name. The fingerprint of a `GIN` index covers its method and operator class (DATABASE-POSTGRES-NAMING-11), and the name of a `BTREE` index without the `nullsNotDistinct` flag is unchanged (DATABASE-POSTGRES-NAMING-14).

### DATABASE-POSTGRES-NAMING-14 — A unique index with the nullsNotDistinct flag always takes the fingerprint name, so it never collides with the plain unique index over the same columns
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-11, DATABASE-ANNOTATION-19

The readable form carries no flag, so a unique index with `nullsNotDistinct` and the plain unique index over the same columns would render one name, and a second reconciliation could not tell them apart by name. The flagged index takes the fingerprint form `<truncated-table>_ix_<8-hex>_u`, whose fingerprint covers the flag (DATABASE-POSTGRES-NAMING-11). The name of an index without the flag, with or without a predicate, is exactly what it was before the flag existed.
