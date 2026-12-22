### DATABASE-TESTKIT-FIXTURE-1 — The provider is selected and acquired once per test class and released when the class is done, while the container mode serves every class of a JVM from one shared container
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-1, DATABASE-TESTKIT-CONTAINERS-22

`beforeAll` selects a provider through the selector and acquires it, then opens the class's reset connection, which `beforeEach` reuses; `afterAll` closes that connection and then releases the provider, so selection and acquisition happen once per class and not once per test. Releasing a provider does not tear down infrastructure shared across classes: the container mode keeps one container per image for the whole test JVM (DATABASE-TESTKIT-CONTAINERS-22). A counter of active containers guards this: a `@Nested` class inherits the same static field and gets its own `beforeAll`/`afterAll` pair, and the provider is acquired when the count rises from zero and released only when it falls back to zero, so a nested class's `afterAll` never releases it while the enclosing class still has tests to run. A released fixture acquires afresh on its next use.

### DATABASE-TESTKIT-FIXTURE-2 — Before each test the database is brought to an empty state with the full current schema and a fresh KekropDatabase is opened, and after it the database is closed
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-1, DATABASE-TESTKIT-CONTAINERS-31, DATABASE-TESTKIT-FIXTURE-15

`beforeAll` opens one reset connection per class, after acquisition, and `afterAll` closes it before releasing the provider. `beforeEach` brings the database to the empty state on that connection as DATABASE-TESTKIT-FIXTURE-15 decides, and then opens the database. In container mode the class reset connection and the per-test database both connect through the retrying establishment of DATABASE-TESTKIT-CONTAINERS-31 (the database through `KekropDatabase.open(DataSource, config)`); in environment mode the user owns the database: nothing is retried and it opens through `KekropDatabase.open(config)`. `afterEach` removes it and closes it. Opening per test makes reconciliation run on every test: on a freshly emptied schema after the full path, finding nothing to do after a data reset. `KekropDatabase.close()` deregisters the instance from the core's own name registry, so the next test's open under the same name is never a duplicate. The reset is per test method, not per class.

### DATABASE-TESTKIT-FIXTURE-3 — A KekropDatabase parameter on a test, @BeforeEach or @AfterEach method resolves to the same per-test database
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-2

The extension supports exactly parameters of type `KekropDatabase`, and the instance handed to `@BeforeEach`, `@AfterEach` and the test method of one test is the same open database, backed by the live server (its raw lane reaches it).

### DATABASE-TESTKIT-FIXTURE-4 — A KekropDatabase parameter on a test-class constructor or a @BeforeAll method fails with a ParameterResolutionException naming both and the reason
- **kind:** req

Where the database has not been opened yet, `resolveParameter` throws `ParameterResolutionException`: "KekropDatabaseExtension has not opened a database at this point: a KekropDatabase parameter is resolvable only on a @Test/@BeforeEach/@AfterEach parameter - not on a test-class constructor and not on @BeforeAll, because the database is opened per test, after the test instance has been constructed." Under `@TestInstance(PER_CLASS)` the opening is after `beforeAll` too. The message names both unsupported points instead of a bare "not resolvable".

### DATABASE-TESTKIT-FIXTURE-5 — A non-static registered field fails with an instruction to declare it static
- **kind:** req
- **depends:** DATABASE-TESTKIT-BUILDER-8

A non-static `@RegisterExtension` field receives only the per-test callbacks, never `beforeAll`, so the provider is never selected. `beforeEach` then throws `KekropTestkitException` ("KekropDatabaseExtension has no database: its beforeAll callback never ran. Declare the field as 'static' ...") instead of a null dereference. `settings()` before any acquisition throws the same exception with the same message.

### DATABASE-TESTKIT-FIXTURE-6 — settings returns the settings the fixture acquired for the current test class
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-1

`KekropDatabaseExtension.settings()` returns the `ConnectionSettings` acquired in `beforeAll`, for a test that needs its own raw `java.sql.Connection` beside the framework path (`settings().openConnection()` is that whole path). It is the deliberate minimum escape hatch: without it a consumer asserting over raw JDBC would have to reach past the testkit entirely.

### DATABASE-TESTKIT-FIXTURE-7 — A failed acquisition releases the selected provider and rethrows the original failure with a close failure attached as suppressed
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-1

`acquireOrRelease` calls `close()` on the selected provider when `acquire()` throws a `RuntimeException` and rethrows that same exception. A `RuntimeException` from `close()` on this path is attached with `addSuppressed` and never replaces the acquisition failure. A successful acquisition keeps the provider. The same mechanic as `KekropLifecycle#rollback`'s suppressed-exception accumulation.

### DATABASE-TESTKIT-FIXTURE-8 — Each fixture instance keeps its own store namespace and provider state
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-1, DATABASE-TESTKIT-FIXTURE-9

The store namespace is keyed on the instance and never on the class alone, so two instances can never write to one store cell and lose each other's `KekropDatabase`, and two instances keep independent provider state. This is instance hygiene, not a mechanism that makes two fixtures on one class work (DATABASE-TESTKIT-FIXTURE-9).

### DATABASE-TESTKIT-FIXTURE-9 — Two KekropDatabaseExtension instances on one test class are not supported
- **kind:** info

Two fixtures on one test class cannot work: (1) both are `ParameterResolver`s answering on the type, so JUnit refuses a `KekropDatabase` parameter with "Discovered multiple competing ParameterResolvers"; (2) each `beforeEach` resets the whole `public` schema before opening (the data reset empties every table of it, the full path drops it) and callbacks run in registration order, so the second reset wipes what the first just built, and `tableNamePrefix` cannot separate them because a reset covers the schema, not a prefix. Supporting it would abandon the per-test whole-schema reset.

### DATABASE-TESTKIT-FIXTURE-10 — databaseName and tableNamePrefix are parameters so that different classes and modules can differ
- **kind:** info
- **depends:** DATABASE-TESTKIT-FIXTURE-9

They are the two values hand-copied fixtures differ in, defaulting to `KekropDatabaseConfig`'s own documented defaults; they are never there so that one class can hold two fixtures.

### DATABASE-TESTKIT-FIXTURE-11 — A consuming module must run its tests single-forked and non-parallel
- **kind:** info
- **depends:** DATABASE-IT-RUNNING-5, DATABASE-TESTKIT-MODES-10

Every test sharing one fixture shares one physical database and resets it between tests, so two tests running concurrently would race that window. This is the same constraint `kekrop-database-it` records for its own rig (DATABASE-IT-RUNNING-5). An unreachable database fails the test; there is no auto-skip and no in-memory substitute (DATABASE-TESTKIT-MODES-10).

### DATABASE-TESTKIT-FIXTURE-12 — The release on a failed acquisition is there because a provider that failed to acquire must still be released
- **kind:** info
- **depends:** DATABASE-TESTKIT-FIXTURE-7

Until the acquisition succeeds the fixture holds no reference to the selected provider, so the ordinary release at the end of the class could not release it, and whatever a provider holds after a half-finished `acquire()` would stay held. `close()` is documented idempotent and a no-op for a provider that holds nothing precisely so it can be called defensively. The reported fact is which provider could not serve and its `remedy()`; a cleanup error displacing it would remove the diagnostic when it is needed most.

### DATABASE-TESTKIT-FIXTURE-13 — database(context) returns the KekropDatabase the fixture opened for the current test, and throws KekropTestkitException when none is open
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-2, DATABASE-TESTKIT-FIXTURE-3

`KekropDatabaseExtension.database(ExtensionContext)` is the public accessor for callers that hold the extension context but no `KekropDatabase` parameter (another extension, a callback). Called with the context of a test, `@BeforeEach` or `@AfterEach`, it returns the same instance the `KekropDatabase` parameter resolves to (DATABASE-TESTKIT-FIXTURE-3), read from the fixture's own store namespace. It never returns `null`: where no database is open (a class-level context, or before `beforeEach` has opened one, or after `afterEach` has closed it) it throws `KekropTestkitException` whose message names the cause - the fixture has opened no database for this context, one exists only between `beforeEach` and `afterEach` of a test. It does not open, reset or close anything.

### DATABASE-TESTKIT-FIXTURE-14 — The fixture keeps, for the whole test JVM, one schema record per JDBC URL, database name and table-name prefix, and a key with no record always takes the full path
- **kind:** req
- **depends:** DATABASE-TESTKIT-FINGERPRINT-1

The key of a record is the triple of the JDBC URL, the database name and the table-name prefix. The record is the schema fingerprint (DATABASE-TESTKIT-FINGERPRINT-1) taken right after the last full build for that key. Different keys never share a record; classes with the same key share it, and it outlives the class and its provider for as long as the JVM runs. The first test of a key in a JVM has no record and so always takes the full path: nothing left on the database by an earlier JVM or by a shared stand is trusted.

### DATABASE-TESTKIT-FIXTURE-15 — Before each test an equal fingerprint selects the data reset, a different or missing record selects the full path, and a failed data reset or fingerprint read fails the test
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-14, DATABASE-TESTKIT-FINGERPRINT-1, DATABASE-TESTKIT-DATARESET-1, DATABASE-TESTKIT-RESET-1, DATABASE-TESTKIT-EXCEPTION-1

On the class's reset connection the fixture takes the fingerprint and compares it with the record of the class's key. Equal: the data reset runs, then the database is opened. Different, or no record: the full path runs, that is `SchemaReset.resetPublicSchema(Connection)` and then the open, and after the successful open a newly taken fingerprint replaces the record. A schema a test changed gives a different fingerprint, so the next test starts on the full path. A failure of the fingerprint read or of the data reset fails the test with a `KekropTestkitException` that names the JDBC URL and carries the cause; the fixture never falls back to the full path on such a failure.
