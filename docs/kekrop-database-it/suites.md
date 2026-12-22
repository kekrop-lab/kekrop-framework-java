### DATABASE-IT-SUITES-1 — The rig's fixtures are ItDatabaseSettings, PostgresItExtension and ItDataSource
- **kind:** info
- **depends:** DATABASE-IT-SETTINGS-1, DATABASE-IT-FIXTURE-1, DATABASE-IT-FIXTURE-6, DATABASE-IT-SUITES-3

The rig has three fixtures: `ItDatabaseSettings` is the `KEKROP_IT_*` binding table resolved through the testkit and cached once per run (DATABASE-IT-SETTINGS-1); `PostgresItExtension` is the per-test `Connection` fixture (DATABASE-IT-FIXTURE-1); `ItDataSource` is the minimal `DataSource` of the write round trip suite (DATABASE-IT-FIXTURE-6). The published extension is exercised live as well (DATABASE-IT-SUITES-3).

### DATABASE-IT-SUITES-2 — The rig itself is proved against a live PostgreSQL
- **kind:** req
- **depends:** DATABASE-IT-FIXTURE-1

Against a live PostgreSQL, the schema reset genuinely resets between test methods (a table one method creates is gone in the next), a plain-JDBC `PreparedStatement` round trip works, and one `PostgresDialect`-rendered `CREATE TABLE` executes.

### DATABASE-IT-SUITES-3 — The published KekropDatabaseExtension lifecycle is exercised against a real PostgreSQL
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-2, DATABASE-TESTKIT-FIXTURE-3

The published `KekropDatabaseExtension`, registered the way an external consumer would (a `static` `@RegisterExtension` field naming this repository's three variables), is exercised against a real PostgreSQL: it resolves an open `KekropDatabase` on a test, `@BeforeEach` and `@AfterEach` parameter (the same per-test database in all three), its raw lane reaches the live server, it resets the database between test methods, and `settings()` supports a raw-JDBC assertion beside the framework path. It is configured with no default for any of the three variables, so the automatic rule (environment first, a self-started container second) runs too, on a database of its own.

### DATABASE-IT-SUITES-5 — Both credential routes of openConnection open a usable connection live
- **kind:** req
- **depends:** DATABASE-TESTKIT-SETTINGS-3

Against a real driver and server, both credential routes of the testkit's `openConnection` open a usable connection: credentials carried in the URL (settings with no user) and a user and password pair.

### DATABASE-IT-SUITES-7 — EntityRegistry is process-wide state, so every suite must leave a valid registry behind
- **kind:** info
- **depends:** DATABASE-IT-SUITES-3

`EntityRegistry` is static and failsafe runs this module in one reused fork, so every suite must leave a valid registry behind: a hand-written fixture standing in for what the handler generates must carry what generated code carries, for example the enum class of an `ENUM` attribute, which `EnumColumnValidator` rejects when it is null.
