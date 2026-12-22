### DATABASE-CORE-RUNNER-1 — ChangeLogRunner applies the change log at open, on the reconciler's connection, strictly before reconciliation
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-23

Package `changelog`. It takes a database-level lock; verify the checksums of already-applied entries (a changed released entry fails startup); walk the `after` chain back from the artifact's release to what the database already has and apply the missing releases in topological order, then the `current` entries; each entry runs in its own transaction together with its bookkeeping row (PostgreSQL DDL is transactional); then strict reconciliation. A database holding an applied release this artifact's history does not contain fails startup naming it and is never touched. The runner is reached through the `Dialect` change-log methods (DATABASE-CORE-DIALECT-23), so core never sees SQL.

### DATABASE-CORE-RUNNER-2 — The neutral model is ChangeLog, ChangeLogRelease, a sealed ChangeLogEntry and AppliedChangeLogEntry
- **kind:** info
- **depends:** DATABASE-CORE-RUNNER-1, DATABASE-HANDLER-CHANGELOG-9

The neutral model is a `ChangeLog` per database (its release heads, plural and empty when nothing is sealed; every release of the history, not merely this artifact's ancestry; and the pending current entries), `ChangeLogRelease`s (id, parent releases, entries, checksum), a sealed `ChangeLogEntry` (a raw statement, a declarative operation or a Java class) and `AppliedChangeLogEntry` history rows. Lists are defensive copies; nothing in the package reads a `.yaml` file (reading and baking is DATABASE-HANDLER-CHANGELOG-9).

### DATABASE-CORE-RUNNER-3 — The lock is taken before the history table is touched and released on every outcome
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-1

`apply` calls `Dialect.lockChangeLog` first (failure: `KekropDatabaseException("Failed to acquire the change-log lock.")`, history table untouched) and `unlockChangeLog` explicitly after success and after a divergence, cycle or checksum failure. A failing release is attached as a suppressed exception to the real failure and never replaces it; on success a failing release throws `KekropDatabaseException`.

### DATABASE-CORE-RUNNER-4 — The lock is a session advisory lock keyed by name and prefix and released explicitly
- **kind:** info

On PostgreSQL `pg_advisory_lock(hashtext(<databaseName>:<tableNamePrefix>)::bigint)`, so two applications sharing a database under a different name or prefix never contend. It is released explicitly, never by closing the connection: a pooled connection's `close()` returns it to the pool without ending its physical session, which would leave the lock held and deadlock every later `open` borrowing that idle connection. This is also what makes two concurrent opens apply every entry exactly once: the second blocks, then finds everything applied.

### DATABASE-CORE-RUNNER-5 — A genuinely empty database is a baseline: everything is recorded as applied and nothing is run
- **kind:** req

The actual schema is introspected BEFORE the history table is created, and the history table's own physical name (`<prefix>schema_history`) is filtered out of that result even if an earlier `open` created it. If no history row exists AND no framework table exists under the prefix, every release, every release's entries and every `current` entry in the artifact's ancestry is recorded with `baseline = true`, no `apply` runs and no DDL; the reconciler called right afterwards builds the schema from the model. A framework table with no history yet defeats the baseline; a Java-class entry naming a missing class is still safely recorded.

### DATABASE-CORE-RUNNER-6 — A crash partway through baseline marking is a known limitation
- **kind:** info
- **depends:** DATABASE-CORE-RUNNER-5

A resumed `open(...)` would see some rows recorded, fall through to the ordinary path and is not guaranteed safe against a schema already built for releases it has no entry rows for. Documented, not solved.

### DATABASE-CORE-RUNNER-7 — The whole ancestry of every head is walked and an applied release outside it fails the open
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-1

Every head is walked backward through `after` (the full transitive closure, never stopping at the first applied release: a hotfix merge can leave a diamond). An applied release id outside that ancestry throws `KekropDatabaseException` naming it and saying to deploy a version that includes it, before anything is changed. The ancestry is applied parents first, in each release's declared `after` order (deterministic for a merge node); a descendant of the head, such as a later release, is never reached.

### DATABASE-CORE-RUNNER-8 — A missing, duplicate or cyclic release fails the open
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-7

`KekropDatabaseException` for a release referenced but not supplied, for a duplicate release id, and for a cycle in the history (named release); the lock is released on each.

### DATABASE-CORE-RUNNER-9 — The connection given to an entry rejects commit, rollback, setAutoCommit and close
- **kind:** req

`entry.apply` receives a guarding proxy: those four calls throw `KekropDatabaseException` saying a change-log entry must not commit, roll back, change autocommit or close the connection itself (the runtime owns the transaction boundary, the connection is borrowed); every other call delegates, `equals` and `hashCode` are the proxy's own. The violation is rolled back like any entry failure.

### DATABASE-CORE-RUNNER-10 — A recorded release or entry is never re-run and a changed checksum fails the open
- **kind:** req

A release whose own row exists is checksum-verified and its entries never revisited; otherwise each entry is individually verified, skipped or applied and only when all succeeded is the release row recorded (a plain follow-up, not inside an entry's transaction). An id already recorded is compared by checksum (`KekropDatabaseException` on a mismatch, for a release and for an entry). Idempotency is keyed by id alone, so a later `open` after a partial failure resumes from exactly the failed entry.

### DATABASE-CORE-RUNNER-11 — Each entry and its history row run in one transaction and a failure rolls back that entry only
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-10

Auto-commit is switched off, the entry's `apply` and `recordChangeLogApplied` run, the transaction commits and the original auto-commit is restored on every path. A failure, including a failing history-row insert, rolls back that entry only, never the release or earlier committed entries.

### DATABASE-CORE-RUNNER-12 — The history table holds releases and entries in one id-space and its name is prefix plus schema_history
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-6

Columns `id` (primary key), `checksum`, `applied_at`, `baseline`; `ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME` is `"schema_history"`. A row's id is either a whole `ChangeLogRelease.id()` (recorded once all its entries succeeded) or one `ChangeLogEntry.id()`; they are never equal within a change log (a caller convention, visibly different naming such as `v<version>` versus a short slug, not mechanically enforced). The table is excluded from orphan dropping (DATABASE-CORE-ORPHAN-6).

### DATABASE-CORE-RUNNER-13 — ChangeLogRegistry keeps the first change log per database and a database with none skips the mechanism
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-2

The first `ChangeLog` registered for a database name is kept and a repeat is ignored. When no provider declared a change log for a database, no change log is applied and the whole mechanism is skipped.

### DATABASE-CORE-RUNNER-14 — Discovery is simply re-run on every open because registration is idempotent
- **kind:** info
- **depends:** DATABASE-CORE-RUNNER-13

Deliberately simpler than the entity registrar's once-per-JVM sticky latch: safe across a same-JVM close and reopen, which the entity registrar's duplicate-registration fail-fast would not tolerate. The cost is one `ServiceLoader.load` and a no-op re-registration per `open`, cheap next to the DDL work. A database's change log is read fresh each time, while an entity's metadata is a permanent per-class fact. `ChangeLogRegistrar` mirrors `KekropEntityRegistrar` (every discovered provider is invoked).
