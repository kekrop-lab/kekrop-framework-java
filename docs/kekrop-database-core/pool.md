### DATABASE-CORE-POOL-1 — ConnectionPool is a deliberately minimal DataSource and production pooling is injected
- **kind:** info

It is the default `DataSource` opened when the caller injects none: fixed size, lazy creation up to that size, a borrow timeout that fails fast rather than hanging, and a `Connection.isValid()` check on borrow with replace-on-dead. Production-grade pooling is injected: an application supplies its own `DataSource` when it opens the database, for example a HikariCP-backed one it owns. Core depends on no pool library and on no JDBC driver. Connection lifetime is owned by a `DataSource`, never one shared singleton `Connection`.

### DATABASE-CORE-POOL-2 — The pool creates connections lazily up to its size and reuses a released one
- **kind:** req
- **depends:** DATABASE-CORE-POOL-1

No physical connection exists until a borrow needs one, never more than `poolSize` are created, and a connection returned to the pool is handed to the next borrower instead of opening a new one.

### DATABASE-CORE-POOL-3 — Borrowing beyond the pool size waits and then fails with KekropDatabaseException
- **kind:** req
- **depends:** DATABASE-CORE-POOL-2

When every connection is borrowed, a borrower blocks until one is released or the borrow timeout (30 seconds for the `DriverManager`-backed constructors, `DEFAULT_BORROW_TIMEOUT_SECONDS`) elapses, then throws `KekropDatabaseException` saying the pool of that size is exhausted. An interrupted wait restores the interrupt flag and throws `KekropDatabaseException`.

### DATABASE-CORE-POOL-4 — A dead idle connection is replaced on borrow and a failed replacement gives its slot back
- **kind:** req
- **depends:** DATABASE-CORE-POOL-2

`Connection.isValid(2)` (a driver exception counts as dead) is checked on borrowing an idle connection; a dead one is aborted and replaced in the same slot. If the replacement fails to connect, the slot is released so the pool does not keep counting a connection that no longer exists.

### DATABASE-CORE-POOL-5 — Pooled connections are proxies whose close returns them and whose abort discards them
- **kind:** req
- **depends:** DATABASE-CORE-POOL-1

`getConnection()` returns a `java.lang.reflect.Proxy` over the physical connection: `close()` returns it to the idle queue, `abort(Executor)` permanently discards it and frees its slot (the closed-never-pooled path `TransactionContext` uses after a failed commit or rollback), and every other method delegates. `equals` and `hashCode` are handled on the proxy itself (identity based, reflexive), never delegated.

### DATABASE-CORE-POOL-6 — closeAll aborts every connection, falls back to close and rejects further borrows
- **kind:** req
- **depends:** DATABASE-CORE-POOL-5

It aborts every tracked connection (idle or, best effort, borrowed), falling back to `close()` when `abort(Executor)` is unsupported or throws, and then rejects every `getConnection()` with `KekropDatabaseException` saying the pool is closed. A connection released after `closeAll` is discarded, not re-queued.

### DATABASE-CORE-POOL-7 — Pool construction validates the url, the size and the timeout
- **kind:** req
- **depends:** DATABASE-CORE-POOL-1

A pool size outside `[1, MAX_POOL_SIZE]`, a non-positive borrow timeout and a blank url throw `KekropDatabaseException`; a missing user is accepted (credentials are then omitted from the connect call).

### DATABASE-CORE-POOL-8 — Per-call credentials and the optional DataSource facilities are not supported
- **kind:** req
- **depends:** DATABASE-CORE-POOL-1

`getConnection(username, password)` throws `SQLFeatureNotSupportedException`, advising `getConnection()` or an injected `DataSource`. `getLogWriter` returns `null`, `setLogWriter` and `setLoginTimeout` are accepted and ignored, `getLoginTimeout` is 0, `getParentLogger` throws `SQLFeatureNotSupportedException`, and `unwrap` and `isWrapperFor` answer by `isInstance`.

### DATABASE-CORE-POOL-9 — The upper pool-size bound guards only absurd input and is not a policy
- **kind:** info

`ConnectionPool.MAX_POOL_SIZE` is 100000. It stops a stray `Integer.MAX_VALUE` from reaching `ArrayBlockingQueue`'s constructor and crashing with a raw `OutOfMemoryError` instead of the addressed exception every other construction-time misconfiguration reports; a sane real-world size stays orders of magnitude below it. The lower bound is `KekropDatabaseConfig`'s own invariant.

### DATABASE-CORE-POOL-11 — The pool is closed by the database only when the database owns it
- **kind:** info
- **depends:** DATABASE-CORE-POOL-6, DATABASE-CORE-DATABASE-7

`KekropDatabase.close()` calls `closeAll()` on a pool built by `open(KekropDatabaseConfig)` and never on an injected `DataSource` (DATABASE-CORE-DATABASE-7).
