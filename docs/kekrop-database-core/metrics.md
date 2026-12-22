### DATABASE-CORE-METRICS-1 — Every metric goes through the kekrop-metrics API and no Micrometer type appears in the module
- **kind:** info
- **depends:** METRICS-ISOLATION-4, WEB-CORE-METRICS-1

`KekropMetrics`, `KekropCounter` and `KekropTimer` of `kekrop-metrics` are the only metrics types the module uses. Implemented the same way as WEB-CORE-METRICS-1; the reason is METRICS-ISOLATION-4.

### DATABASE-CORE-METRICS-2 — A core-owned pool registers four gauges, a borrow timer and a timeout counter and an injected DataSource none
- **kind:** req
- **depends:** DATABASE-CORE-METRICS-1

`db.pool.connections.active` (`size` minus idle, never a separately counted "borrowed" field), `.idle` (the idle queue's size), `.pending` (only borrowers actually blocked waiting for a release or the timeout, never the two non-blocking fast paths) and `.max` (the configured size, constant); the timer `db.pool.borrow` wraps the whole `getConnection()` and records whether it succeeds or throws; the counter `db.pool.borrow.timeouts` increments exactly when a borrow gives up with the fail-fast `KekropDatabaseException`. When the application injects its own `DataSource` (for example HikariCP) pool metrics are that pool's own business, documented and not guessed.

### DATABASE-CORE-METRICS-3 — Pool metrics are tagged pool with the database's registry name
- **kind:** req
- **depends:** DATABASE-CORE-METRICS-2

The `ConnectionPool(url, user, password, poolSize, poolName)` constructor carries the tag; `KekropDatabase.open(KekropDatabaseConfig)` passes `config.name()`. The other constructor shapes delegate with the fixed name `"default"`.

### DATABASE-CORE-METRICS-4 — Without the pool tag two named databases would share one gauge series
- **kind:** info
- **depends:** DATABASE-CORE-METRICS-3

`KekropMetrics.gauge`'s contract: a same name and tags identity keeps the FIRST supplier.

### DATABASE-CORE-METRICS-5 — CRUD round trips record one db.client.operations timing tagged operation, table and outcome
- **kind:** req
- **depends:** DATABASE-CORE-METRICS-1

`operation` is `insert`, `update`, `delete` (the shared path of `delete` and `deleteIfExists`) or `select` (`get`, `count`, `list` and `fetchPage` are all reads); `table` is the already-baked `TableMeta.name()`, never SQL text or a bind value; `outcome` is `success` or `error`, decided by whether `TransactionContext.withConnection` returns or throws. Exactly one timing per DB round trip, wrapping only the `withConnection` call, never the hook and `notNull` work before any SQL is built.

### DATABASE-CORE-METRICS-6 — The raw lane and reconciliation DDL are deliberately not instrumented
- **kind:** info
- **depends:** DATABASE-CORE-METRICS-5

A raw-lane `table` tag would come from caller-written SQL text, an unbounded value, and DDL is not instrumented either. Nothing in `kekrop-database-core` emits a `ddl` operation value.
