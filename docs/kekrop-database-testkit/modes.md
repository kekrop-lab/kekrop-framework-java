### DATABASE-TESTKIT-MODES-1 — Mode selection prefers a named database, then a Testcontainers container, then fails
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-3

With `TestDatabaseMode.AUTOMATIC` (the default) the fixture's candidate list is the environment provider first and the Testcontainers provider second. When connection settings are explicitly present the testkit connects to that database even if Testcontainers is on the classpath, because naming a database is a deliberate act (the CI path and the shared-stand path). When nothing is named and Testcontainers is on the test classpath, the testkit starts a PostgreSQL container itself. When neither can serve, selection fails (DATABASE-TESTKIT-MODES-3).

### DATABASE-TESTKIT-MODES-2 — The selector returns the first available candidate in the caller's order and acquires nothing
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-1

The selector returns the first available candidate in the caller's order and acquires nothing: acquisition is the caller's step, so a provider that provisions infrastructure does so exactly once, at a point the caller controls. The order is the caller's and is significant.

### DATABASE-TESTKIT-MODES-3 — With no provider available selection throws a KekropTestkitException naming every candidate's remedy, never skipping
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-2

`select()` throws `KekropTestkitException` when no candidate is available. The message starts "No test database is available", lists one line per candidate (`id`: its `remedy()`), adds "(they are tried in the order listed)" when there is more than one candidate, then the selection note when one was given, and ends by stating that the testkit never skips a test and never substitutes an in-memory database. Because the message is built from each candidate's own `remedy()`, it grows correctly as providers are added instead of going stale against a hardcoded string.

### DATABASE-TESTKIT-MODES-4 — A selector cannot be built over an empty candidate list
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-2

A selector cannot be built over an empty candidate list: the mistake is refused at construction, naming the real cause instead of surfacing later as "no database available".

### DATABASE-TESTKIT-MODES-5 — A pinned TestDatabaseMode narrows the candidate list and never reorders it
- **kind:** req

The fixture's candidate list holds, per mode: `AUTOMATIC` the environment provider then the Testcontainers provider; `ENVIRONMENT` only the environment provider, so Testcontainers is not tried even when it is on the classpath; `TESTCONTAINERS` only the Testcontainers provider, so connection settings are not consulted even when present. The override never adds a third rule.

### DATABASE-TESTKIT-MODES-6 — A pinned mode names itself in the failure, and the automatic rule adds no note
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-3, DATABASE-TESTKIT-MODES-5

When a mode is pinned and nothing can serve, the fixture passes the selector a one-line note: "Only this mode was tried: the fixture pinned it with mode(TestDatabaseMode.<MODE>). Drop that call to let the testkit choose automatically (an explicitly named database first, a Testcontainers-started one second)." Under `AUTOMATIC` the note is `null` and nothing is added, because the candidate list already is every mode there is.

### DATABASE-TESTKIT-MODES-8 — The manual override exists for transitive Testcontainers and lives in the candidate list, not in the selector
- **kind:** info

The case it exists for is narrow and real: Testcontainers arriving transitively (a test dependency of a test dependency) into a run meant for a shared database, and the reverse, a run that must use a disposable database although settings happen to be named. Without it either is a dead end. It lives in `candidates()` because "which modes may serve" is a property of the list that assembles them; putting it anywhere else would leave two places deciding the same thing. It is needed rarely.

### DATABASE-TESTKIT-MODES-9 — The selection note is free text because the selector knows nothing about modes
- **kind:** info
- **depends:** DATABASE-TESTKIT-MODES-6

A shortened candidate list would otherwise produce a failure silent about the mode never tried: a reader seeing only "set `MYAPP_IT_JDBC_URL`" while Testcontainers sits on the classpath could not tell that their own `mode(...)` call is the reason. The note is a `String` and not a `TestDatabaseMode` parameter on purpose: the selector walks a list, and the caller owns what the list means.

### DATABASE-TESTKIT-MODES-10 — No provider available is a failure rather than a skip, for the same reason as in kekrop-database-it
- **kind:** info
- **depends:** DATABASE-TESTKIT-MODES-3, DATABASE-IT-RUNNING-4

There is no auto-skip, no `@EnabledIf` detection and no in-memory substitute anywhere in the module, the same rule `kekrop-database-it` holds itself to (DATABASE-IT-RUNNING-4). A green run that silently tested nothing is a false negative, which is worse than a red build.

### DATABASE-TESTKIT-MODES-11 — A TestDatabaseProvider has three separately meaningful phases plus a remedy line
- **kind:** info
- **depends:** DATABASE-TESTKIT-MODES-2

`isAvailable()` is cheap and free of side effects, because it is asked of every candidate including those then passed over. `acquire()` is called on the one selected provider, at most once per instance until it is closed (a closed provider may be acquired again), only after `isAvailable()` answered `true`; it throws `KekropTestkitException` if the provider cannot serve after all. `close()` releases what `acquire()` took, is idempotent, is a no-op for a provider that owns nothing and throws no checked exception (it runs from a JUnit `afterAll`). `id()` is a short stable never-blank name and `remedy()` a never-blank instruction phrased as an action.
