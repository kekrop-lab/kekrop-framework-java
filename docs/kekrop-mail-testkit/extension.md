### MAIL-TESTKIT-EXTENSION-1 — The extension is a JUnit 5 extension built on KekropDatabaseExtension and declared through a builder on a static @RegisterExtension field
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-1, DATABASE-TESTKIT-FIXTURE-2, DATABASE-TESTKIT-BUILDER-8

`KekropMailExtension` is created from a `KekropDatabaseExtension` and drives that database fixture itself: the test class registers only the mail extension, on a `static` `@RegisterExtension` field, and the database fixture is acquired and reset exactly as the database test kit says (DATABASE-TESTKIT-FIXTURE-1, DATABASE-TESTKIT-FIXTURE-2). The extension has no `@ExtendWith(Class)` form, for the reason DATABASE-TESTKIT-BUILDER-8 gives: the database name, table prefix and variable names are not constants.

### MAIL-TESTKIT-EXTENSION-2 — Before each test the mail module is started against that test's fresh database, and after it the module is shut down
- **kind:** req
- **depends:** MAIL-TESTKIT-EXTENSION-1, MAIL-MODULE-2, MAIL-ENQUEUE-3, DATABASE-TESTKIT-FIXTURE-2

After the fixture has opened the test's `KekropDatabase`, `beforeEach` starts the mail module with `mail.database` naming that database, so `KekropMail.enqueue` works in the test and in `@BeforeEach` methods that run after the extension's callback. `afterEach` shuts the module down before the database closes, after which `enqueue` fails with `IllegalStateException` again (MAIL-ENQUEUE-3). The outbox table is the one the database fixture reconciled in the emptied schema, so a test starts with an empty outbox.

### MAIL-TESTKIT-EXTENSION-3 — The mail module is started without the background sender, and no thread of the test kit sends anything
- **kind:** req
- **depends:** MAIL-TESTKIT-EXTENSION-2, MAIL-SENDER-1, MAIL-SENDER-14, MAIL-TESTKIT-MAILBOX-3

The extension starts neither the lifecycle module's `started()` sender thread nor any other thread that claims or sends. A message enqueued in a test therefore stays in the outbox, unsent, until the test calls `deliverAll()` (MAIL-TESTKIT-MAILBOX-3); the test, not a timer, decides when sending happens.

### MAIL-TESTKIT-EXTENSION-4 — The consumer's own mail.* settings apply in tests; only the four required keys get placeholder values when the consumer has not set them
- **kind:** info
- **depends:** MAIL-TESTKIT-EXTENSION-2, MAIL-MODULE-3, MAIL-TESTKIT-CONNECTOR-1, MAIL-CONFIG-1

The module's `init` refuses a startup without `mail.smtp.host`, `mail.smtp.port`, `mail.smtp.security` and `mail.from` (MAIL-MODULE-3). The settings are resolved as in production (MAIL-CONFIG-1) from the consumer's test configuration, so keys such as `mail.max-body-size` and `mail.outbox.keep-body` behave as they do in production. Only when one of those four keys is not set does the test kit supply a placeholder value for it, because every message goes through the capturing connector (MAIL-TESTKIT-CONNECTOR-1) and no network connection is opened. A value the consumer did set is never replaced, except that `mail.database` names the database of the test fixture (MAIL-TESTKIT-EXTENSION-2).

### MAIL-TESTKIT-EXTENSION-5 — A TestMailbox parameter on a test, @BeforeEach or @AfterEach method resolves to the same per-test object
- **kind:** req
- **depends:** MAIL-TESTKIT-EXTENSION-2, MAIL-TESTKIT-MAILBOX-1, DATABASE-TESTKIT-FIXTURE-4

The extension supports parameters of type `TestMailbox`. The instance handed to `@BeforeEach`, `@AfterEach` and the test method of one test is the same object, and a different test gets a new one. On a test-class constructor or a `@BeforeAll` method, where no mail module is started yet, `resolveParameter` throws `ParameterResolutionException` naming both unsupported points, as DATABASE-TESTKIT-FIXTURE-4 does for the database.

### MAIL-TESTKIT-EXTENSION-6 — A non-static registered field fails with an instruction to declare it static
- **kind:** req
- **depends:** MAIL-TESTKIT-EXTENSION-1, DATABASE-TESTKIT-FIXTURE-5

A non-static `@RegisterExtension` field never gets `beforeAll`, so the database fixture is never acquired. `beforeEach` then throws `KekropTestkitException` telling the author to declare the field `static`, the failure DATABASE-TESTKIT-FIXTURE-5 describes for the database extension, and never a null dereference.

### MAIL-TESTKIT-EXTENSION-7 — A consuming module must run its tests single-forked and non-parallel
- **kind:** info
- **depends:** DATABASE-TESTKIT-FIXTURE-11, MAIL-TESTKIT-EXTENSION-1

The extension shares one physical test database and one process-wide mail state (the started module) across the tests of a class, so the constraint DATABASE-TESTKIT-FIXTURE-11 states for the database test kit applies unchanged.
