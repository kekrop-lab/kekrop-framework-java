### DATABASE-IT-TESTKIT-1 — The rig runs on the published testkit and so makes the framework its own first consumer
- **kind:** info

Two implementations of one thing means the published one rots, because it stops being the one anybody actually runs. Migrating this repository's own rig is the only honest proof that the artifact works, the same dogfooding argument `kekrop-database-e2e` rests on for the runtime path.

### DATABASE-IT-TESTKIT-4 — PostgresItExtension is a thin Connection-shaped fixture over the testkit mechanisms
- **kind:** info

The testkit's `KekropDatabaseExtension` resolves a `KekropDatabase` parameter while every suite here takes a `java.sql.Connection`, so `PostgresItExtension` stays a thin `Connection`-shaped fixture over the testkit's mechanisms. Its settings resolution and schema reset are the testkit's, its shape is this module's.

### DATABASE-IT-TESTKIT-5 — KekropDatabaseExtension does not resolve a Connection
- **kind:** info
- **depends:** DATABASE-IT-TESTKIT-4

The testkit fixture opens a `KekropDatabase` per test, which runs registrar discovery and schema reconciliation over whatever `EntityRegistry` holds, while the suites deliberately assert against a schema containing only what the test itself created. `KekropDatabaseExtension` therefore does not resolve a `Connection`, and the suites' signatures are not rewritten to fit the tool.
