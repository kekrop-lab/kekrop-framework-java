### DATABASE-HANDLER-YAML-1 — A database's change log is the directory kekrop/schema-changes/<database name>/ holding current.yaml and v<version>.yaml files
- **kind:** req

Read relative to `classesDir` (`src/main/resources/kekrop/schema-changes/<database name>/` in the source tree). Any other file name, or a subdirectory, under a database's directory is a violation naming it, and a stray file sitting directly under `kekrop/schema-changes` is a violation (`expected a database directory ... found a file instead`). A release file name must match `v<version>.yaml`; the release id is the file name minus `.yaml`.

### DATABASE-HANDLER-YAML-2 — current.yaml is a top-level YAML list of pending entries, and an absent or empty file is no pending entries
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-1

An absent file or one that parses to an empty document is never a violation. A document that is not a list is a violation (`current.yaml must be a YAML list of entries`). Never a wrapper object.

### DATABASE-HANDLER-YAML-3 — A v<version>.yaml is a mapping with after, checksum, snapshot and optional entries
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-1

`after` is a list of parent release ids (omitted or empty means a root release), `checksum` is a SHA-256 hex string, `snapshot` is a required mapping, and `entries` is a list whose omission or emptiness is legal (every release is a DAG node). A missing or blank `checksum`, a missing `snapshot`, a non-list `entries` or a document that is not a mapping is a violation.

### DATABASE-HANDLER-YAML-4 — An entry is an id plus exactly one of seven operation keys
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-1

The keys are `rename-column`, `rename-table`, `drop-column`, `drop-table`, `add-column`, `change-type` and `java`. A missing or blank `id`, an unknown key, zero or more than one operation key, an operation that is not a mapping, and a missing or blank required field are each a violation. Malformed YAML syntax is a violation, and a malformed entry is skipped so parsing continues over the rest of the tree.

### DATABASE-HANDLER-YAML-5 — The seven operation shapes use physical table and column names with the prefix included
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-4

`rename-column: {table, from, to}`, `rename-table: {from, to}`, `drop-column: {table, column}`, `drop-table: {table}`, `add-column: {table, column: {name, type, length?, precision?, scale?, notNull?, collation?}, fill}`, `change-type: {table, column, to: {type, length?, precision?, scale?, notNull?, collation?}, using}` and `java: {class, affects: {table, column, type, length?, precision?, scale?, notNull?, collation?}}`. No prefix is added or stripped when an entry is read, matching `SchemaOperation`'s convention.

### DATABASE-HANDLER-YAML-6 — A column shape takes a ColumnType constant name, resolved defaults, a notNull defaulting to false and an optional collation
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-5, DATABASE-COLLATION-1, DATABASE-HANDLER-YAML-17

An unknown `type` is a violation listing the known constants. An omitted `length`, `precision` or `scale` resolves to the framework default of the `ColumnType` when it applies and `-1` when it does not, like `AttributeMeta`'s "resolved values only" contract. The optional `collation` key is the database name of the column's collation, by the same rules as the `collation` member of `@Attribute` (DATABASE-COLLATION-1): an omitted or empty value means none declared, and the shape resolved from it carries no collation. `change-type`'s `to` and `java`'s `affects` never repeat the column's name: it is always the operation's own `column` field.

### DATABASE-HANDLER-YAML-7 — add-column needs a fill of random-uuid for STRING or UUID or a typed constant for LONG, INT, BOOL, STRING, TEXT or UUID, and change-type needs a non-blank using
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-5, DATABASE-HANDLER-YAML-13, DATABASE-POSTGRES-DDL-11

`fill` is the bare string `random-uuid` (a `STRING` or `UUID` column only) or the one-key mapping `{constant: <value>}` on a column of type `LONG`, `INT`, `BOOL`, `STRING`, `TEXT` or `UUID`, the value rules per type being those of DATABASE-HANDLER-YAML-13. `random-uuid` on any other column type is a violation naming both accepted types. A constant on any other column type (`DECIMAL`, `DATE`, `TIMESTAMP`, `ENUM`, `JSONB`) is a violation naming the entry and the column type. A missing `fill` or `column` mapping is a violation. A blank `using` is a violation, narrowing included. `java` requires `class` and an `affects` mapping.

### DATABASE-HANDLER-YAML-8 — A release snapshot maps each table to a columns list of full shapes with optional indexes and foreignKeys, and a names-only list is refused
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-6

Each table value is a mapping with a required `columns` list (each entry the same `{name, type, length?, precision?, scale?, notNull?, collation?}` an `add-column`'s `column` uses, parsed by the same code, so a column with a declared collation records it in full and a column without one records no `collation` key, leaving every existing sealed snapshot and checksum valid), an optional `indexes` list (`{columns, unique, where}`, with no index method or operator class recorded) and an optional `foreignKeys` list of `SnapshotTable.ForeignKey` records (`{column, referencedTable}`), recorded for completeness and never read by the diff (an index or foreign-key difference is never destructive). A table whose value is a list of bare column names (`kekrop_user: [id, name, version]`) is a violation naming that format: no type, length, precision, scale or notNull can honestly be recovered from a bare name.

### DATABASE-HANDLER-YAML-9 — The snapshot is build-time bookkeeping and never part of the baked runtime ChangeLogRelease
- **kind:** info
- **depends:** DATABASE-HANDLER-YAML-8

The runtime record carries `id`, `after`, `entries` and `checksum` only; `snapshot` exists for this handler's validation and oracle.

### DATABASE-HANDLER-YAML-10 — A release's checksum covers after, entries and snapshot canonically, and a per-entry checksum is computed the same way
- **kind:** req

The checksum is the SHA-256 hex (lower-case, 64 characters) over `CanonicalJson` of the raw parsed `after`, `entries` and `snapshot` subtree: map keys sorted, list order preserved (entry application order and `after` order are significant), so formatting, indentation and comments never matter and only a content change does. A mismatch is a violation (`recorded checksum ... does not match its content ... this sealed release file was edited after it was sealed`), also when the file was tampered without touching its `checksum` field. An entry's runtime checksum (`ChangeLogEntry#checksum()`) is a separate value over that one entry's raw node, never authored in either file.

### DATABASE-HANDLER-YAML-11 — A version string is an opaque id and is never parsed, compared numerically or assumed sortable
- **kind:** info
- **depends:** DATABASE-HANDLER-YAML-3

The release id is used only for `after`-graph identity and equality, matching `ChangeLogRunner`'s contract (it treats `id` purely as an opaque DAG-node identifier). Releases are sorted by id only to make the bake order deterministic, never file-walk order.

### DATABASE-HANDLER-YAML-12 — The build-time value types mirror the runtime ones by value so the module keeps no compile dependency on kekrop-database-core
- **kind:** info
- **depends:** DATABASE-HANDLER-STRUCTURE-7, DATABASE-HANDLER-YAML-6

`ChangeLogYamlOperation`, `ChangeLogYamlEntry`, `ChangeLogYamlRelease`, `ChangeLogYamlDatabase`, `ColumnShape` and `SnapshotTable` mirror the runtime sealed hierarchy and its field shapes; `ColumnShape` and `SnapshotTable` are public so `TableHandler` can hold them without a second mirror record. `ColumnShape` carries the optional collation of DATABASE-HANDLER-YAML-6 like the runtime `AttributeMeta` it mirrors, so a baked change-log entry reproduces a collated column in full.

### DATABASE-HANDLER-YAML-13 — A fill constant must be of the YAML type of its column type, with no coercion between types
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1

The constant's YAML type must match the column type exactly and is never converted: `LONG` takes a whole number within the long range; `INT` takes a whole number within the `int` range, by the same whole-number rule (a fractional or out-of-range value is a violation and is never truncated or wrapped); `BOOL` takes a value the YAML reader yields as a boolean, so a string such as `"false"` and a number such as `0` or `1` are violations; `STRING`, `TEXT` and `UUID` take a value the YAML reader yields as a string. A violation names the entry and the offending value, and is collected with the other violations (DATABASE-HANDLER-CHANGELOG-1).

### DATABASE-HANDLER-YAML-14 — A non-string scalar constant on a STRING, TEXT or UUID column is a violation that tells the author to quote the value
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-13

A number, a boolean or a date on a `STRING`, `TEXT` or `UUID` column is a violation whose message tells the author to put the value in quotes. This includes an unquoted YAML 1.1 boolean word (`no`, `yes`, `on`, `off`) that the YAML reader yields as a boolean: it is never read back as the text of the word.

### DATABASE-HANDLER-YAML-15 — A STRING constant must fit the column length, no string constant may contain NUL, and a UUID constant must parse as a UUID
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-13

A `STRING` constant longer than the column's resolved `length` is a violation; the length is counted in characters (Unicode code points), as PostgreSQL `varchar(n)` counts, never in UTF-16 code units. A `STRING`, `TEXT` or `UUID` constant containing the NUL character (U+0000) is a violation. A `STRING` or `TEXT` constant whose modified-UTF-8 encoding exceeds 65535 bytes (the class-file constant limit) is a build-time violation, never a code generation failure. A `UUID` constant must be in the canonical 8-4-4-4-12 hexadecimal form; any other text, including text `java.util.UUID.fromString` would leniently accept (such as `1-1-1-1-1`), is a violation and is never normalized. Each violation names the entry and the offending value.

### DATABASE-HANDLER-YAML-16 — A whole-valued decimal number is accepted as a LONG or INT constant, as its integer value
- **kind:** info
- **depends:** DATABASE-HANDLER-YAML-13

The YAML reader yields `1.0` as a floating-point number, and an author writing a whole number in that notation means its integer value. A `LONG` or `INT` constant therefore accepts a finite number whose exact decimal value is whole and within the column's range (`1.0` is `1`); a fractional value such as `1.5` is a violation, as are infinity, NaN and a value outside the range. The accepted value is exact, never rounded.

### DATABASE-HANDLER-YAML-17 — A collation in an entry or snapshot column shape on a type other than STRING or TEXT is a violation naming the column and the type
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-6, DATABASE-COLLATION-1, DATABASE-HANDLER-VALIDATION-23

A non-empty `collation` in an `add-column` column, a `change-type` `to`, a `java` `affects` or a snapshot column whose `type` is neither `STRING` nor `TEXT` is a violation, by the same rule as DATABASE-HANDLER-VALIDATION-23 for an attribute, naming the entry (or snapshot table), the column and the type, and collected with the other violations. A `collation` that is not a string is a violation. A blank or empty value is read as none declared and is never a violation.
