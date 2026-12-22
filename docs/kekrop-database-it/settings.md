### DATABASE-IT-SETTINGS-1 — ItDatabaseSettings binds the rig to the variables KEKROP_IT_JDBC_URL, KEKROP_IT_DB_USER and KEKROP_IT_DB_PASSWORD
- **kind:** req

The public constants `ENV_JDBC_URL`, `ENV_USER` and `ENV_PASSWORD` hold exactly those three names. `.gitlab-ci.yml` sets all three to reach the pipeline's own `postgres` service, and the `kekrop-database-e2e` sandboxes read the same names, so no fixture or test code changes between a local and a CI run.

### DATABASE-IT-SETTINGS-2 — Candidates are tried in a fixed order: the explicitly named database first, the self-started container second
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-1

`ItDatabaseSettings` selects through a `TestDatabaseProviderSelector` over an `EnvironmentDatabaseProvider` bound to the three variables, then a `TestcontainersDatabaseProvider` on `TestcontainersDatabaseProvider.DEFAULT_IMAGE`. When the variables name a database it wins, which is the CI path and the path of a developer who sets them by hand.

### DATABASE-IT-SETTINGS-11 — When neither candidate can serve, resolution fails and never skips
- **kind:** info
- **depends:** DATABASE-IT-SETTINGS-2, DATABASE-TESTKIT-MODES-3

The failure is the selector's, as DATABASE-TESTKIT-MODES-3 describes.

### DATABASE-IT-SETTINGS-3 — No variable has a hardcoded default, so an unset or blank variable means no database was named
- **kind:** req
- **depends:** DATABASE-TESTKIT-ENVIRONMENT-2

Each `EnvironmentDatabaseProvider.Binding` carries an explicit `null` default. An absent or blank `KEKROP_IT_JDBC_URL` makes the environment provider unavailable, falling through to the self-started container; a blank `KEKROP_IT_DB_USER` or `KEKROP_IT_DB_PASSWORD` next to a set URL supplies no credentials (`null`), the credentials-in-URL or trust-auth case, never a resolved-but-wrong literal. Having no default is what lets the container mode apply.

### DATABASE-IT-SETTINGS-4 — The local container image is the testkit DEFAULT_IMAGE and the pin is recorded once in INFRA
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-8, DATABASE-E2E-CI-1, INFRA-GITLAB-15

The rig starts `TestcontainersDatabaseProvider.DEFAULT_IMAGE` unmodified (DATABASE-TESTKIT-CONTAINERS-8). The pin, the list of CI jobs that carry it as a service, and the rule that those service images and that constant change together, are INFRA-GITLAB-15 (DATABASE-E2E-CI-1). The major (18) also matches `PostgresDialect.supportedServerMajorVersion()`; only the major is constrained across repositories, the patch level is this project's own pin.

### DATABASE-IT-SETTINGS-5 — resolve acquires the winning provider at most once per run, caches it and releases it from a shutdown hook
- **kind:** info

`ItDatabaseSettings.resolve()` is `synchronized`; the first successful call acquires the selected provider, caches the settings for the life of the JVM and registers one shutdown hook (thread `kekrop-database-it-rig-release`) that closes the provider, a no-op for the environment-provided database and a container stop for the self-started one. Later calls return the cached settings without selecting again.

### DATABASE-IT-SETTINGS-6 — A failed acquisition is not cached and a half-started provider is released
- **kind:** info
- **depends:** DATABASE-IT-SETTINGS-5, DATABASE-TESTKIT-FIXTURE-7

If the selected provider's `acquire()` throws, nothing is remembered and no hook is registered, so the next call selects and acquires again from scratch: a transient failure (a Docker daemon that was not up yet) is not made permanent for the run. The half-started provider is released as in DATABASE-TESTKIT-FIXTURE-7.

### DATABASE-IT-SETTINGS-7 — open opens a fresh connection through the testkit's openConnection and propagates the SQLException unchanged
- **kind:** req
- **depends:** DATABASE-TESTKIT-SETTINGS-4

`ItDatabaseSettings.open()` is `resolve().openConnection()`: one new physical connection the caller owns, with no private copy of the `user != null` branch. An unreachable database surfaces as the driver's own `SQLException`, so the test and the `verify` build fail with its diagnostic; there is no auto-skip anywhere in the rig.

### DATABASE-IT-SETTINGS-8 — ItDatabaseSettings is the rig's binding table and implements none of the resolution
- **kind:** info

It owns the variable names, which are this repository's internal naming that the testkit deliberately refuses to hardcode (a consumer using `DND_IT_*` would otherwise have to adopt this prefix); the testkit owns the mechanics (reading the variables, the fallback, the availability check).

### DATABASE-IT-SETTINGS-9 — The provider is acquired per run because two callers have no shared state channel
- **kind:** info
- **depends:** DATABASE-IT-FIXTURE-6

`resolve()` is a plain static method reached from `PostgresItExtension` (which has a JUnit `ExtensionContext`) and from `ItDataSource#getConnection()` (a plain `DataSource` built inside a test body, with none), and both draw on one JVM-wide connection pool built from it; `open()` is the plain static method of the tests that need a fresh physical connection (DATABASE-IT-FIXTURE-6). Reproducing `KekropDatabaseExtension`'s `beforeAll`/`afterAll`-counted lifecycle would mean threading extension state into a caller that structurally cannot receive it. A run-scoped singleton costs no isolation: every suite already resets the whole `public` schema per test method, so no isolation ever came from container boundaries. One container per local `mvn verify` run matches the one shared database of the CI service container.
