### DATABASE-CORE-DATABASE-1 — KekropDatabase is a real instance with a named static registry
- **kind:** info

It holds its `DataSource`, its resolved `Dialect`, its `TransactionContext`, one shared `CrudExecutor` and one `RawExecutor`, built at open time. `open(...)` both creates and registers it under `KekropDatabaseConfig.name()` (default `"default"`) in a static `ConcurrentHashMap`-backed registry. Beside `open`, `get`, `close`, `transaction`, `joinableTransaction`, `isTransactionBound()`, `withConnection` and `table` it offers the raw lane (`query`, `queryAs`, `execute`), the contract-method call targets (`save`, `delete`, `deleteIfExists`) and the accessors `dialect()` and `config()`.

### DATABASE-CORE-DATABASE-2 — open registers the database under its name and a duplicate name fails fast
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-1, DATABASE-CORE-OPEN-8

After a successful `open`, `get(config.name())` returns that instance. Opening a second database under a name already open throws `KekropDatabaseException` saying a database is already open under that name and to choose a distinct `KekropDatabaseConfig.name()`; the duplicate is detected before schema reconciliation (DATABASE-CORE-OPEN-8) and the first database stays registered.

### DATABASE-CORE-DATABASE-3 — get(name) returns the open database or fails with an addressed exception
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-1

When no database is open under that name, `get(name)` fails with an addressed `KekropDatabaseException` ("No database is open under name ...").

### DATABASE-CORE-DATABASE-4 — get() resolves the database named default, else the sole open one, else fails
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-3

The database registered under `DEFAULT_NAME` if there is one; otherwise the only open database; otherwise `KekropDatabaseException`: either none is open, or several are and none is named default, naming every open registry entry and pointing at `get(String)`. Static access before any `open` always fails fast, never an NPE.

### DATABASE-CORE-DATABASE-5 — The generated save and delete resolve the default database on every call
- **kind:** info
- **depends:** DATABASE-CORE-DATABASE-4, DATABASE-HANDLER-CONTRACT-4

The handler-generated `save()` and `delete()` bodies are single calls `KekropDatabase.get().save(this)` and `.delete(this)`. Resolution is per call, through the registry, never cached on the entity or at codegen time, so the "database not open" fail-fast comes from `get()` for free and reopening a database under a different instance is seen at once by every already-generated entity. `KekropDatabase` and `KekropEntity` are ordinary compiled classes, so a direct external call resolves; no `GeneratedSupport`-style indirection is needed (the exact shapes are DATABASE-HANDLER-CONTRACT-4).

### DATABASE-CORE-DATABASE-6 — close deregisters this exact instance and is idempotent
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-1

`close()` removes the registry entry only if it still maps to this very instance, so a stale handle from an earlier `open` under a since-reopened name cannot evict the new registration; closing twice is a no-op.

### DATABASE-CORE-DATABASE-7 — The database closes the pool it built and never an injected DataSource
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-6

Opening a database from its configuration alone builds a `ConnectionPool` (pool metrics tagged with the database name) and `close()` closes it. Opening it against an application-supplied `DataSource` is the production-pooling seam: that `DataSource` stays with whoever supplied it and is never closed, even when it is itself a `ConnectionPool` an application passed in or shared across databases. Ownership is decided by which way the database was opened, never by `instanceof`.

### DATABASE-CORE-DATABASE-8 — A failed open closes the pool it owns and leaves an injected DataSource alone
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-7

Any `RuntimeException` from the open path after the owned pool exists (registrar failure, dialect failure, schema reconciliation after lazily opening a physical connection, the duplicate-name race) closes that pool before rethrowing, so a failed `open(cfg)` leaves no physical connection open with nothing holding a reference to it. The database is not registered.

### DATABASE-CORE-DATABASE-9 — save, delete, deleteIfExists, transaction, joinableTransaction, isTransactionBound, withConnection and table delegate to the database's own executors
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-1, DATABASE-CORE-RAW-1

`save(KekropEntity)`, `delete(KekropEntity)` and `deleteIfExists(KekropEntity)` are one-line delegations into this instance's `CrudExecutor` (so they reach the resolved dialect), deliberately non-generic: there is no return type to refine, erasure yields the same descriptor, and the erased shape avoids bridge-method concerns at the handler-generated call site. `transaction` (both overloads), `joinableTransaction` (both overloads), `isTransactionBound()` and `withConnection` delegate to its `TransactionContext`; `table(Class)` returns a `TableController` bound to the shared `CrudExecutor`. The raw lane methods delegate to its `RawExecutor` (DATABASE-CORE-RAW-1).

### DATABASE-CORE-DATABASE-10 — The raw lane and the accessors have no facade beyond KekropDatabase
- **kind:** info
- **depends:** DATABASE-CORE-DATABASE-1

`dialect()` backs the CRUD, DDL and reconciliation machinery and is not part of the application-facing surface.

### DATABASE-CORE-DATABASE-12 — Everything lives on KekropDatabase and there is no static facade class
- **kind:** info

There is no dedicated static facade class for the contract-method call targets: it would be a class whose only purpose is being a codegen target, and it would still need a `CrudExecutor` accessor of its own. `CrudExecutor` stays otherwise unexposed (no public accessor) and is reached only through `save`, `delete`, `deleteIfExists` and `table(Class)`.

### DATABASE-CORE-DATABASE-13 — withConnection serves generated persistence code and is not part of the application-facing surface
- **kind:** info
- **depends:** DATABASE-CORE-DATABASE-9

`KekropDatabase.withConnection(ConnectionCallback)` is public so that generated persistence code and framework collaborators can reach the one execution point of `TransactionContext` (DATABASE-CORE-DATABASE-9); application code does not call it, and its callback shape is not an application contract.
