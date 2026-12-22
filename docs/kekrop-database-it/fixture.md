### DATABASE-IT-FIXTURE-1 — PostgresItExtension gives every test method a connection in fresh-connect session state to an emptied public schema
- **kind:** req
- **depends:** DATABASE-TESTKIT-RESET-1, DATABASE-IT-FIXTURE-6

As a `BeforeEachCallback`, `AfterEachCallback` and `ParameterResolver`, it borrows one connection from the JVM-wide pool that `ItDataSource` serves (DATABASE-IT-FIXTURE-6), resets the `public` schema with the testkit's `SchemaReset.resetPublicSchema(Connection)` (two separate statements) before the test body sees the connection, resolves it as a parameter of type `java.sql.Connection` on any test method, and closes it in `afterEach`, which returns it to the pool. The connection the test body sees has the session state of a fresh connect, and its `close()` restores that state before it goes back to the pool (DATABASE-IT-FIXTURE-6). Every test method therefore starts from a guaranteed-empty schema, whatever an earlier test left behind. Usage is `@ExtendWith(PostgresItExtension.class)`.

### DATABASE-IT-FIXTURE-2 — A failed reset discards the connection before rethrowing
- **kind:** req
- **depends:** DATABASE-IT-FIXTURE-1, DATABASE-TESTKIT-FIXTURE-7

The connection reaches `afterEach` only through the extension store, so a failure of the reset in `beforeEach` does not hand the connection to the test; it discards the connection itself (closed, never returned to the pool) and rethrows the original failure. Returning it would put a connection of unknown state back into the pool, where every later borrower could fail the same way; leaving it unreleased would exhaust the shared pool under `reuseForks=true` (one JVM for the module). Either way one real failure would become a cascade of failed borrows. A failure to discard on that path is attached to the original failure as suppressed (the same rule as DATABASE-TESTKIT-FIXTURE-7).

### DATABASE-IT-FIXTURE-3 — Only a java.sql.Connection parameter is supported
- **kind:** req
- **depends:** DATABASE-IT-FIXTURE-1

`supportsParameter` answers `true` exactly for a parameter of type `Connection`. `resolveParameter` throws `ParameterResolutionException` ("PostgresItExtension.beforeEach did not populate the connection store ...") if the store holds no connection; that is structurally unreachable through the public API and is a defensive addressed failure instead of an NPE deeper in the test.

### DATABASE-IT-FIXTURE-4 — An unreachable database fails the test with the SQLException unchanged
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-10

`beforeEach` is declared `throws Exception` and lets a `SQLException` from a failed borrow from the pool propagate, so an unreachable database fails the test and the `verify` build; there is no auto-skip or enabled-if detection in the fixture. The testkit holds itself to the same rule (DATABASE-TESTKIT-MODES-10).

### DATABASE-IT-FIXTURE-5 — The reset is per test method, destructive and unconditional, because the rig owns the database
- **kind:** info

`DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public;` runs as two separate statements, not as a semicolon-joined string, so it does not rely on driver support for multi-statement text. This rig owns its database outright, test infrastructure only, with no production path. The scope is per test method, not per class, and is the isolation level every suite depends on; the reset itself is the testkit's `SchemaReset`.

### DATABASE-IT-FIXTURE-6 — ItDataSource serves connections from one lazily built, JVM-wide ConnectionPool that PostgresItExtension shares
- **kind:** req
- **depends:** DATABASE-IT-SETTINGS-7, DATABASE-IT-FIXTURE-1

`ItDataSource` serves every connection request from one `ConnectionPool` shared by the whole JVM, built lazily from `ItDatabaseSettings.resolve()` through its public `(url, user, password, poolSize)` constructor. Every connection it serves has the session state of a fresh connect on borrow: an open transaction (an explicit `BEGIN` under autocommit included) is rolled back and session settings, temp tables and advisory locks are reset. `close()` restores it again before the connection returns to the pool, so an idle one holds no transaction or lock. A connection whose state cannot be restored, on borrow or on return, is discarded (never pooled). `PostgresItExtension` borrows from it too (DATABASE-IT-FIXTURE-1). `ItDatabaseSettings.open()` is not served from the pool: it stays a fresh connection the caller owns, used only where a test needs its own concurrent connections or a different role (lock, race and limited-role tests, a separate testkit reset connection).

### DATABASE-IT-FIXTURE-7 — A pooled connection's close returns it to the pool because the core borrows one per operation and closes it
- **kind:** info
- **depends:** DATABASE-IT-FIXTURE-6, DATABASE-IT-SETTINGS-9

`org.kekrop.database.core.connection.TransactionContext#withConnection` borrows one connection per operation and closes it afterwards. A connection that `ItDataSource` hands out returns to the pool on `close()` instead of ending its physical session, so that borrow-one-per-operation-and-close contract holds and the next `CrudExecutor` call borrows a usable connection again. A `DataSource` that handed back one shared connection whose `close()` really closed it would break the second call in any test. Pooling keeps a test run from crossing the host-mapped database port for every operation. `ItDataSource` is the caller with no `ExtensionContext`, which is why the pool is JVM-wide rather than extension-scoped (DATABASE-IT-SETTINGS-9).
