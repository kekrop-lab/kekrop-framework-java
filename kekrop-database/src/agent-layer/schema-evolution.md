# kekrop-database — Schema Evolution Rules

For every agent-core role (architect, coder, reviewer, qa) working on a Task/MR that touches a persisted
entity (a `@Table`/`@TableSuperclass` class) or a `kekrop/schema-changes/` file, in a project that
depends on `kekrop-database`. Names below are exactly `kekrop-database`'s own — see its `README.md` §13
for the full mechanism; this file states only the rules an agent must follow, not the reference.

## 1. The core rule

Without a change-log entry, the framework applies only a **non-destructive** schema change: a new table,
a new nullable column, widening a column, relaxing a `NOT NULL` constraint, an index/foreign-key create
or a drop-then-recreate, or setting a column `NOT NULL`.

**A destructive change needs an explicit change-log entry:** dropping a column or table, renaming a
column or table, changing a column's type (narrowing included), or adding a **user** `NOT NULL` column
to a table that already holds rows.

**Framework-owned columns are exempt, always.** The implicit `id`/`version` columns and the three
opt-in columns (`created_at`, `updated_at`, `external_id`) are filled in deterministically by the
framework itself and never need a change-log entry, however many rows the table already holds. This
exemption is about framework-owned columns only — never a project's own columns or tables.

`database.schema-changes` (default `strict`) governs what happens when a destructive change has no
covering entry: `strict` fails outright, naming what is missing; `auto` runs it anyway, unconditionally
— never use `auto` on a database whose data matters.

## 2. Intent is the user's

A model change that could be read as a rename (data kept) or as a drop-plus-add (data discarded) is
never the agent's own call. Ask the user which one they mean, and never default to the destructive
reading "because it's simpler".

## 3. Reading a failure

A `strict`-mode build or startup failure names the missing entry and suggests its text. Copy the
suggestion that matches the user's stated intent into `current.yaml`. Never respond to the failure by
switching `database.schema-changes` to `auto`, disabling the check some other way, or deleting/editing
data by hand to make the failure go away — those defeat the whole point of the check.

## 4. Immutability tied to release

Entries in `current.yaml` are freely editable up to release. `mvn kekrop:seal-schema-changes` seals them
into `v<version>.yaml`, which is then frozen by a checksum verified at both build time and startup — a
sealed file is never hand-edited again. Correcting or extending a sealed release's schema is always a
**new** entry in `current.yaml`, never an edit of an already-sealed file.

## 5. Operations and escape hatches

Pick the narrowest operation that expresses the change; reach for the Java-class entry only when nothing
declarative fits:

* `rename-column` / `rename-table` — keep the data, change only the name.
* `drop-column` / `drop-table` — discard the data outright.
* `add-column` with a `fill` value — a new populated column on a table that already has rows.
* `change-type` with a `using` expression — a column's type changes (narrowing included); `using` is the
  raw SQL conversion applied to every existing value.
* A Java class implementing `org.kekrop.database.SchemaChange`, referenced from the change log — the
  **last resort**, for a data transformation no declarative shape above can express.

## 6. Forward-only

There is no rollback. A mistake already sealed into a released `v<version>.yaml` is corrected by a new,
forward-only entry in `current.yaml` — never by editing or deleting the sealed one.

## 7. Role duties

* **Coder** — every persisted-entity change in an MR ships with its own change-log entry, or is purely
  non-destructive (rule 1); never leaves the two out of step.
* **Reviewer** — a persisted-entity change with no covering entry, or an edit of an already-sealed
  release file, is a Bucket-A finding: the build-time check (rule 4) is its oracle.
* **QA** — the forgotten-entry check (the released snapshot(s) plus the change log, checked against the
  current model) is part of the execution oracle.
* **Architect** — a Task that touches persisted entities states up front whether the change is
  non-destructive or which change-log entries it needs.
