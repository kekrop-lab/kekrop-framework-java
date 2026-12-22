# `kekrop-database-core`

**Internal; it arrives through the dialect.** The runtime of the database feature: `KekropDatabase` (the entry
point), the connection pool, transactions, the generated CRUD, the raw lane and schema reconciliation. It depends
on `kekrop-database` only, never on a JDBC driver: everything vendor-specific is behind the `Dialect` interface,
which [`kekrop-database-postgres`](../kekrop-database-postgres/README.md) implements.

You do not add it yourself. Add `kekrop-database-postgres` and this module comes with it. To use the feature, see
the [`kekrop-database` README](../kekrop-database/README.md); for opening a database by hand, transactions, the raw
lane and metrics, see its [reference](../kekrop-database/REFERENCE.md).

Good to know when you meet it in your code or logs:

* **`KekropDatabaseModule`** is a `KekropModule`, found by `ServiceLoader`. `KekropLifecycle.start()` uses it to
  open and, at the end, close the database. It takes a `KekropDatabaseConfig` from the registry if your code put
  one there; otherwise it reads the `database.*` keys of `kekrop.properties` and the environment. If neither
  supplies `database.url`, the start fails with `KekropMissingRegistryEntryException`.
* **Readiness.** `KekropDatabaseModule.ready()` pings a pooled connection (a 1-second check): `false` before the
  database is open, when the ping fails, and from the moment shutdown begins.
* **Schema plan.** The whole reconciliation plan runs in one transaction on one connection, as a batch: all its
  statements commit together or none does, so a failed start leaves none of its changes. A failure becomes a
  `KekropDatabaseException` that names the SQL of the failing statement when it can be found. The trigram extension
  (`pg_trgm`) is created once, before the plan, and outside that transaction; it is never dropped. It needs the
  `CREATE` privilege on the database, or an administrator installs it beforehand.
* **Metrics** (through `kekrop-metrics`, only for the pool this module owns, not for a `DataSource` you passed in):
  `db.pool.connections.active`, `.idle`, `.pending`, `.max` (gauges, tag `pool`), `db.pool.borrow` (timer),
  `db.pool.borrow.timeouts` (counter), and `db.client.operations` (timer, tags `operation`, `table`, `outcome`) over
  every generated CRUD call.
* **Settings.** The `database.*` keys are listed in the [`kekrop-database` README](../kekrop-database/README.md#settings).
