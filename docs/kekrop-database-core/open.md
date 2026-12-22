### DATABASE-CORE-OPEN-1 — Both open overloads resolve the configured dialect exactly once and fail fast without registering
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-4, DATABASE-CORE-DIALECT-7

`DialectResolver.resolve(config.dialect())` runs once per open, at config-application time: an unknown or ambiguous dialect fails `open(...)` with `KekropDatabaseException` and the database is not registered; with exactly one `Dialect` discovered and none configured it is auto-selected. The resolved dialect is held on the instance (`dialect()`).

### DATABASE-CORE-OPEN-2 — Schema reconciliation runs on a connection borrowed from the DataSource before the database is registered
- **kind:** req
- **depends:** DATABASE-CORE-OPEN-7

A failure there, including failing to obtain the connection, fails `open(...)` with `KekropDatabaseException` and the database is not registered. The connection is released immediately afterwards whatever the outcome. Obtaining it ("Failed to obtain a connection for schema reconciliation at open().") and releasing it ("Failed to release the connection after schema reconciliation at open().") are diagnosed separately, so a close failure after a successful reconciliation is never misreported as a borrow failure.

### DATABASE-CORE-OPEN-3 — The server major version is compared with the dialect's before any reconciliation and a mismatch fails the open
- **kind:** req
- **depends:** DATABASE-CORE-OPEN-2, DATABASE-CORE-OPEN-4

On the same borrowed connection, strictly before `SchemaReconciler` runs, `Dialect.supportedServerMajorVersion()` is compared with `Connection.getMetaData().getDatabaseMajorVersion()`. A difference throws `KekropDatabaseException` naming the dialect, the expected and the found major version, and no DDL is planned or executed. A failure to read the server metadata is a separate `KekropDatabaseException` that never reaches reconciliation and is never misreported as a release failure. The check is unconditional for every configured dialect.

### DATABASE-CORE-OPEN-4 — The version guard is abstract with no opt-out and reuses KekropDatabaseException
- **kind:** info

`supportedServerMajorVersion()` has no default body and no sentinel opt-out value: a future implementor that never overrode it would silently lose the guard with no build-time signal. No new exception type is added: a startup or configuration failure is not an application-catchable condition like `KekropOptimisticLockException`, so `KekropDatabaseException` is reused. Only the major version is constrained; the patch level stays each dialect's business.

### DATABASE-CORE-OPEN-5 — A registered change log is applied on the same connection strictly before reconciliation
- **kind:** req
- **depends:** DATABASE-CORE-OPEN-2, DATABASE-CORE-RUNNER-1

`ChangeLogRegistry.discoverAndResolve(config.name())` finds the `ChangeLog` for the database; when one exists `ChangeLogRunner.apply` runs on the SAME connection after the version guard and strictly before `SchemaReconciler.reconcile`, and the history table's physical name is passed to the reconciler as an always-known name. With no change log registered the whole mechanism is skipped and `open` behaves as it did before change logs existed.

### DATABASE-CORE-OPEN-6 — The enum-value scan runs after reconciliation on the same connection and before registration
- **kind:** req
- **depends:** DATABASE-CORE-OPEN-2, DATABASE-CORE-ENUMCHECK-1

A stored value that matches no declared constant of its column's enum aborts `open(...)` exactly like a reconciliation failure, so the caller never receives a half-usable database object.

### DATABASE-CORE-OPEN-7 — The open sequence is registrar, dialect, duplicate check, version guard, change log, reconcile, enum scan, register
- **kind:** info
- **depends:** DATABASE-CORE-REGISTRY-13

In that order: every generated registrar is invoked once per JVM (it must precede reconciliation, which reads `EntityRegistry.all()`); the dialect is resolved; the duplicate-name check runs; the version guard, the change log, `SchemaReconciler` and `EnumColumnValidator` run on one borrowed connection; the database is constructed and put into the registry with `putIfAbsent`.

### DATABASE-CORE-OPEN-8 — An open under a name already in use fails before any schema reconciliation and two concurrent opens of one name register only one
- **kind:** info
- **depends:** DATABASE-CORE-DATABASE-8

A duplicate-name `open(...)` is rejected by a cheap in-memory check before schema reconciliation borrows a connection, so it never runs DDL against a live database; two concurrent opens of one name still end with exactly one registered database. Closing the owned pool on any failed open is DATABASE-CORE-DATABASE-8.
