# `kekrop-database`: schema changes

At every startup the framework makes the database match your entities. This page explains what it does on its own,
what it refuses to do until you say so, and the small change log you write to say so with your data preserved.
Back to the [README](README.md); the other details are in the [reference](REFERENCE.md).

## Contents

* [The core rule](#the-core-rule)
* [`strict` and `auto` mode](#strict-and-auto-mode)
* [File layout](#file-layout)
* [Writing an entry](#writing-an-entry)
* [The release step](#the-release-step)
* [Release history and hotfixes](#release-history-and-hotfixes)
* [Reading a failure](#reading-a-failure)
* [Agent layer](#agent-layer)

## The core rule

**Without a change-log entry, the framework only ever applies a change that cannot lose data:** a new
table, a new nullable column, widening a column's length/precision, relaxing a `NOT NULL` constraint, an
index/foreign-key create or a drop-then-recreate (neither carries data), or setting a column `NOT NULL`.

**Anything that changes or destroys existing data needs an explicit change-log entry:** dropping a
column or table, renaming a column or table, changing a column's type (including narrowing it), or
adding a **user** `NOT NULL` column to a table that already holds rows.

**Framework-owned columns are exempt from this rule entirely.** The implicit `id` and `version`
columns, and the three opt-in columns — `created_at`/`updated_at` (`@Table(createdAt = true, updatedAt =
true)`) and `external_id` (`@Table(externalId = true)`) — are filled in
deterministically by the framework itself (the database's own clock for the timestamps, a generated
UUIDv7 for `external_id`) and never need a change-log entry, however many rows the table already holds.
The core rule above is about **your own** columns and tables only.

## `strict` and `auto` mode

Config key `database.schema-changes` (env `DATABASE_SCHEMA_CHANGES`) selects one of two values, default
**`strict`**:

* **`strict`** — a planned destructive change with no covering entry fails `open(...)` outright, naming
  exactly what is missing and suggesting the entry text to fix it (see "Reading a failure" below).
  Nothing is executed and no data is touched.
* **`auto`** — an unconditional reconcile-and-drop: a destructive change simply runs. Meant for a throwaway database (a local dev box, a disposable test fixture) — never a database
  whose data matters.

An unrecognised value fails config loading, naming the two allowed ones.

## File layout

Your change log lives at `src/main/resources/kekrop/schema-changes/<database name>/`, in whichever
Maven module assembles your final application. Two kinds of file live there:

* **`current.yaml`** — freely editable, a plain YAML list of the entries you are preparing for the
  *next* release. An absent file, or an empty one, means "nothing pending".
* **`v<version>.yaml`** — one file per released version, written for you by the release step below and
  never hand-edited again: once sealed, a release file is frozen — its content is checked against a
  `checksum` field on every build and every startup, and a changed file is refused, naming it.

**One change log per database, not per Maven module.** If your application's tables come from entities
declared across several modules, they still share the one change log for the database they all end up
in — there is no per-module change log to keep in step separately.

In that assembling module the build sees the `@Table` entities of its dependency modules too: each entity
module ships a generated `META-INF/kekrop/database-tables.yaml` in its jar, and the build merges these
descriptions with your own entities (applying your table-name prefix). The forgotten-entry check, the schema
snapshots and `kekrop:seal-schema-changes` therefore cover entities from every module; you write nothing by
hand for this. Two modules declaring the same physical table fail the build, naming both. An entity jar built
by an older framework version has no such description: the build fails naming that artifact — rebuild it with
the current framework version.

**One database, one program per prefix.** Every table that carries your prefix and has no class in your program counts
as an orphan, so a second program that shares the database and the prefix sees the first one's tables as orphans. In
`strict` mode its start is refused, and the suggested entries would rename or drop the first program's table, with
its data. Do not write them: give each program its own `database.table-name-prefix` (for example `signup_`), and each
touches its own tables only.

**Names are physical**, exactly as they exist in the database — the table-name prefix
(`database.table-name-prefix`, default `kekrop_`) included, and never added or stripped for you. If your
entity's logical table is `user` and your prefix is the default, write `kekrop_user` in every entry.

## Writing an entry

Each entry in `current.yaml` is one YAML mapping: an `id` (any string, unique within the file) plus
exactly one operation key. The four declarative shapes:

```yaml
- id: rename-user-full-name
  rename-column: {table: kekrop_user, from: name, to: full_name}

- id: rename-order-history-table
  rename-table: {from: kekrop_legacy_order, to: kekrop_order_history}

- id: drop-user-legacy-flag
  drop-column: {table: kekrop_user, column: legacy_flag}

- id: drop-legacy-audit-table
  drop-table: {table: kekrop_legacy_audit}
```

**Adding a new, populated column** needs a `fill` value to seed the existing rows — a typed constant
(`{constant: <value>}` on a `LONG`, `INT`, `BOOL`, `STRING`, `TEXT` or `UUID` column) or a
framework-generated random value:

```yaml
- id: add-user-tier
  add-column: {table: kekrop_user, column: {name: tier, type: LONG, notNull: true}, fill: {constant: 0}}

- id: add-user-active
  add-column: {table: kekrop_user, column: {name: active, type: BOOL, notNull: true}, fill: {constant: true}}

- id: add-user-locale
  add-column: {table: kekrop_user, column: {name: locale, type: STRING, length: 16, notNull: true}, fill: {constant: "en"}}

- id: add-user-referral-code
  add-column:
    table: kekrop_user
    column: {name: referral_code, type: STRING, length: 36, notNull: true}
    fill: random-uuid   # STRING or UUID columns only
```

`fill: random-uuid` gives every existing row its own database-generated UUIDv7: on a `STRING` column as
its canonical text, on a `UUID` column as a native `uuid` value with no text cast. On any other column
type the change log is refused.

A constant must be of the YAML type of its column type; nothing is converted, and a violation is reported
at build time naming the entry and the value:

* `LONG` and `INT` take a whole number within the type's range (`1.0` counts as `1`; `1.5` or an
  out-of-range value is refused, never truncated).
* `BOOL` takes a YAML boolean; the string `"false"` and the numbers `0`/`1` are refused.
* `STRING`, `TEXT` and `UUID` take a YAML string, so quote a value that YAML would read as another type
  (a number, a date, or an unquoted `no`/`yes`/`on`/`off`). A `STRING` constant must fit the column
  `length` (counted in characters), none may contain the NUL character, and a `UUID` constant must be in the
  canonical 8-4-4-4-12 hexadecimal form.
* A constant on a `DECIMAL`, `DATE`, `TIMESTAMP`, `ENUM` or `JSONB` column is refused.

`column` takes the same shape your entity's own `@Attribute` does — `type` (one of the framework's
`ColumnType` values), and, where relevant, `length` (defaults to the type's own default), `precision`/
`scale` (decimal types), `collation` (a `STRING`/`TEXT` column; same rules as
`@Attribute(collation = ...)`), and `notNull` (default `false`). A `change-type` or `add-column` over a
collated column renders `COLLATE`, so the column keeps its collation right after the entry runs; give those
entries the column's `collation`, otherwise the entry drops it and the next reconciliation restores it.
Release snapshots record a collation only when one is declared, so sealed snapshots and checksums of
existing releases stay valid.

**Changing a column's type — narrowing included — is `change-type`, and it always needs a `using`
expression:** raw SQL text the database runs to convert every existing value, e.g. a `CAST` or a
`substring(...)` for a narrower length:

```yaml
- id: narrow-user-full-name
  change-type:
    table: kekrop_user
    column: full_name
    to: {type: STRING, length: 50, notNull: true}
    using: "substring(full_name, 1, 50)"
```

**A conversion no declarative operation expresses** — a data transformation, not merely a shape change —
is a Java class implementing `org.kekrop.database.SchemaChange`:

```java
public class BackfillUserTierFromLegacyRank implements SchemaChange {
    @Override
    public void apply(Connection connection) throws SQLException {
        // read/convert/write via 'connection'; must not commit/rollback/close it,
        // and must be deterministic for a given database state.
    }
}
```

with a public no-arg constructor. Reference it from the change log, declaring the table/column it
touches and its resulting shape so the build-time checks below can reason about the change without ever
running your class:

```yaml
- id: backfill-user-tier
  java:
    class: com.example.app.BackfillUserTierFromLegacyRank
    affects: {table: kekrop_user, column: tier, type: LONG, notNull: true}
```

The framework instantiates it fresh and runs it once, inside the entry's own transaction — it must not
commit, rollback or close the connection it is given.

## The release step

Once a version is ready to ship, run **`mvn kekrop:seal-schema-changes`** — once, in your own release
step, after the version is set to a real (non-`-SNAPSHOT`) value and before the release commit. It is
never bound to a build phase, so an ordinary `mvn verify`/`mvn install` never touches your change-log
files.

For every database it finds, the goal turns `current.yaml` into `v<version>.yaml` (computing which
earlier releases it descends from, and a checksum, automatically — you never type either by hand) and
empties `current.yaml`, ready for the next release. It refuses outright, writing nothing, if: the target
`v<version>.yaml` already exists; the version is still a `-SNAPSHOT`; or the change log does not
actually explain every destructive change your entities now need (the same check the build already runs,
see below) — run a build that reaches at least `process-classes` (a plain `mvn compile` is enough)
before sealing, so the goal has something current to check against.

## Release history and hotfixes

Released files form a family tree, not a straight line: each carries an `after` list naming its own
parent release(s), computed for you at sealing time as "every release file not already named as
somebody's parent". On `open(...)`, the framework walks backward from your artifact's own release(s)
through `after`, applies whatever the database does not have yet (in order, each entry in its own
transaction), then reconciles the schema. A hotfix built from an older release line applies only its own
line — it never reaches for a sibling release your artifact's own change-log tree never named, even one
that has since shipped further down the main line. A database recording an applied release your
artifact's own history does not contain fails startup, naming that release and telling you to deploy a
version that includes it — touching nothing.

A brand-new database with nothing recorded yet is **baselined**: every entry your artifact knows about
is recorded as already applied, without ever actually running its SQL, and the schema is built straight
from your current entities. The change log only ever *runs* an entry against a database that already
holds data from before that entry existed.

There is no rollback. A mistake is corrected by a new, forward-only entry — never by editing or deleting
an already-sealed one.

## Reading a failure

* **At build time, a forgotten entry** — a `mvn` build fails naming every destructive difference your
  entities now have against the change log, with one suggested entry per plausible intent (e.g. both
  `rename-column` and `drop-column` for a column that vanished while a differently-named one appeared) —
  paste whichever one matches your actual intent into `current.yaml`. This check never touches a
  database — it compares your entities against the change log's own recorded history.
* **At build time, an edited sealed release** — a `v<version>.yaml` whose content no longer matches its
  own recorded `checksum` fails the build by name; a sealed file is meant to be frozen, never hand-edited.
* **At startup, in `strict` mode** — `KekropDatabase.open(...)` throws naming the same kind of
  destructive operation(s) and the same suggested entry text; nothing was executed and no data was
  touched. If it names a table that is not yours (another program's, on the same database), do not apply
  the suggestion; see "One database, one program per prefix" above.
* **At startup, a changed or tampered release** — the SAME checksum check runs again here, against what
  the database itself has recorded as already applied; a mismatch fails `open(...)` by name, before
  anything further runs.
* **At startup, a release the database has but this artifact does not know** — naming that release and
  telling you to deploy a version that includes it; nothing is touched.


## Agent layer

Only if your project is developed with the agent-core roles. `kekrop-database` publishes a second
artifact next to its jar: the same `groupId:artifactId:version`, classifier `agent-layer`, type `zip`. It carries
rules for those roles about schema changes: the core rule above, the `strict` / `auto` split, and what each role
does when a task touches a persisted entity or a file under `kekrop/schema-changes/`. Your application code
neither depends on it nor references it. The content of the zip is in
[`src/agent-layer/`](src/agent-layer/).
