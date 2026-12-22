### DATABASE-E2E-EVOLUTION-1 — Schema evolution is proved by four standalone sandboxes because change logs are keyed per database name
- **kind:** info

The standing oracle for the declarative change log with `strict` and `auto` reconciliation: `schema-evolution-upgrade-app`, `schema-evolution-hotfix-app`, `schema-evolution-strict-mode-app` and `schema-evolution-forgotten-entry-app`. Each is its own Maven project and not a nested reactor: a change-log directory and its baked `ChangeLog` registrar are keyed per `KekropDatabaseConfig.name()`, and two divergent release histories for the same table need two independent artifacts to be a faithful proof, not one artifact wearing two hats.

### DATABASE-E2E-EVOLUTION-2 — Every sealed release file is produced for real by seal-schema-changes against the fixture's earlier shape
- **kind:** info

Each sealed `v<version>.yaml` any of the four ships was produced offline with `mvn kekrop:seal-schema-changes`, never hand-authored: a release's checksum is computed over canonical JSON and a hand-typed value would fail the first parse.

### DATABASE-E2E-EVOLUTION-3 — The upgrade and hotfix sandboxes share one ancestry and then diverge, each in its own sandbox
- **kind:** info
- **depends:** DATABASE-E2E-EVOLUTION-1

Both declare a `SeEvoCustomer` entity on the same change-log database name `se_evo_customer` and ship byte-identical `v1.yaml` (a root release, no entries) and `v2.yaml` (`rename-column`, `name` to `full_name`): the shared parent a real hotfix and its mainline would both carry. The upgrade sandbox adds `v3.yaml` (`add-column` `loyalty_code`, `fill: random-uuid`), its own head; the hotfix sandbox adds `v2h.yaml` (`change-type` on `full_name` narrowing it to length 50 with `using: substring(full_name, 1, 50)`), which descends from the same `v2`. An entity and the divergent release file it needs cannot coexist with the other's on one classpath.

### DATABASE-E2E-EVOLUTION-4 — A real upgrade across two sealed releases renames and adds a column and preserves every pre-existing row
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-3, DATABASE-CORE-RUNNER-10

`SeEvoCustomer` in the upgrade sandbox declares the fully evolved shape (`full_name`, `loyalty_code`). A table seeded by raw SQL in the `v1` shape, already holding rows (standing in for data predating the change log), is opened against: the framework applies `v2` then `v3` for real, never a baseline because a framework table already exists under the prefix, and every pre-existing row survives the rename and the per-row `random-uuid` backfill.

### DATABASE-E2E-EVOLUTION-5 — A tampered release checksum refuses the next open naming the release and leaves the data untouched
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-4, DATABASE-CORE-RUNNER-10

After a successful open, the recorded `v2` checksum in the history table is corrupted by hand (standing in for a released file, or its recorded checksum, changing after sealing). The next `open(...)` refuses naming `v2`, and the row data written by the first open is unchanged.

### DATABASE-E2E-EVOLUTION-6 — A hotfix line applies its own narrowing change and never pulls the sibling release in
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-3, DATABASE-CORE-RUNNER-7

`SeEvoCustomer` in the hotfix sandbox declares only `full_name` at the narrowed length. A `v1`-shaped table seeded by raw SQL, including a row whose name is longer than the narrowed length, is opened against: `v2` then `v2h` apply for real, the long name is truncated exactly per the entry's `using` expression, every row survives, and the table never grows the sibling sandbox's `loyalty_code` column, which is the DAG property.

### DATABASE-E2E-EVOLUTION-7 — On a fresh database a pending entry is baselined, recorded as applied but never executed
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1, DATABASE-CORE-RUNNER-5

`SeEvoBaselineWidget` declares only `name`; its change-log directory `se_evo_baseline_widget` has a `current.yaml` with a `rename-column` entry from a column (`legacy_name`) the model never had. Opening against a genuinely fresh database follows the baseline path (DATABASE-CORE-RUNNER-5): the entry is recorded as already applied without ever running (real SQL against a nonexistent column would fail outright), the table is built straight from the model, and the history row for the entry reads `baseline = true`.

### DATABASE-E2E-EVOLUTION-8 — A divergent populated table refuses the whole strict open before any DDL runs
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1, DATABASE-CORE-STRICT-4

`SeEvoDivergentAccount` declares a user `NOT NULL` column `email` with no covering entry anywhere. A table seeded by raw SQL that already holds a row and has no such column is opened in `strict`: the whole plan refuses before any DDL, naming the table and `email`; the column stays absent and the pre-existing row count is unchanged.

### DATABASE-E2E-EVOLUTION-9 — Framework-owned columns are exempt from the strict check and are backfilled on a populated table
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1, DATABASE-CORE-SEED-5, DATABASE-CORE-SEED-7

`SeEvoLegacyMember` declares `@Table(externalId = true, createdAt = true, updatedAt = true)` over a plain `email` attribute. A table seeded by raw SQL in the pre-flag shape, already holding rows and none of the three framework-owned columns, opens in `strict` with no entry at all (the exemption holds in `strict` and `auto`), and every row ends with its own distinct generated `external_id` (a canonical UUIDv7) and `created_at` and `updated_at` backfilled from the database's own clock.

### DATABASE-E2E-EVOLUTION-10 — The same divergent premise in auto mode does not silently succeed because PostgreSQL rejects the column addition
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-8

`auto` skips `enforceStrictMode` and executes the plan as is, but a user `NOT NULL` column added to a populated table with no seed (no entry, hence no `fill`) has no value to backfill the existing row with in either mode; the rendered `ALTER TABLE ... ADD COLUMN email ... NOT NULL` (no `DEFAULT` clause) is rejected by PostgreSQL itself. `KekropDatabase.open(...)` throws, the column never lands and the row count stays `1`.

### DATABASE-E2E-EVOLUTION-11 — A forgotten change-log entry fails the build with the suggested entry text, and the failure is pinned to that cause
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-5, MAVEN-PLUGIN-TESTING-1, DATABASE-HANDLER-ORACLE-5, DATABASE-E2E-SANDBOX-11

`SeEvoForgottenAccount` renamed the column its already sealed `v1.yaml` declares (`status`) to `state`, with `current.yaml` deliberately empty. The `generate` goal's `process-classes` execution fails outright, `ForgottenEntryOracle` naming the destructive difference and suggesting the exact `rename-column` entry that would cover it; `verify.groovy`, run by the invoker's post-build hook (DATABASE-E2E-SANDBOX-11), greps the captured build log for that suggestion and the affected table's physical name, so any other build failure is not accepted. It uses the same `invoker.buildResult = failure` plus `verify.groovy` convention as the plugin's `broken-descriptor` sandbox (MAVEN-PLUGIN-TESTING-1).

### DATABASE-E2E-EVOLUTION-12 — A drop-table entry removes the seeded orphan table for real
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1

The pre-existing physical table `kekrop_se_evo_orphan_ledger`, seeded by raw SQL and already holding a row, is an orphan under the framework's table-name prefix with no registered entity. The change log applies the drop before the reconciler sees it as an orphan (the "covered by an entry" ordering of `SchemaReconciler`), so `open(...)` succeeds and the table is genuinely gone; without the entry it would be the strict refusal of EVOLUTION-8.

### DATABASE-E2E-EVOLUTION-13 — A drop-column entry drops the column for real and preserves every surviving row and column
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1

`SeEvoTrimmedRecord` no longer declares the pre-existing `legacy` column; the covering entry drops it.

### DATABASE-E2E-EVOLUTION-14 — A rename-table entry preserves rows under the new physical name
- **kind:** req
- **depends:** DATABASE-E2E-EVOLUTION-1

`SeEvoWidgetRenamed` maps to the table's new name; the pre-existing physical table under the old name already holds rows that the entry must preserve across the rename.
