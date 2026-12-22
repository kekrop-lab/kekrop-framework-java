### DATABASE-TESTKIT-BUILDER-1 — build() requires jdbcUrlVariable unless the fixture is pinned to the Testcontainers mode
- **kind:** req

`KekropDatabaseExtension.builder()...build()` throws `KekropTestkitException` when no `jdbcUrlVariable(...)` was given, because the testkit imposes no environment-variable naming of its own and has no name to fall back to. The message suggests naming the project's own variable or pinning `mode(TestDatabaseMode.TESTCONTAINERS)`. A fixture pinned to `TESTCONTAINERS` reads no variable, so it needs none; every other mode, `AUTOMATIC` included, still requires it. A variable alone, with no default, is enough.

### DATABASE-TESTKIT-BUILDER-2 — A default with no variable beside it is refused for all three pairs under every mode
- **kind:** req

`jdbcUrlDefault`, `userDefault` and `passwordDefault` each require their variable, or `build()` throws `KekropTestkitException` ("... was given without <variable setter>(...): a default with no variable beside it can never be overridden from the environment. Name the variable too."). The URL pair is checked first and unconditionally, so a `jdbcUrlDefault(...)` with no variable is refused even under a `TESTCONTAINERS` pin, where the generic "a variable is required" check is switched off. Dropping the pin would not rescue it; it would only change which check refuses it.

### DATABASE-TESTKIT-BUILDER-3 — A password variable without a user variable is refused and a user variable alone is accepted
- **kind:** req

`build()` throws `KekropTestkitException` for `passwordVariable(...)` without `userVariable(...)`: both connect paths the fixture feeds, `ConnectionSettings.openConnection()` and `kekrop-database-core`'s `ConnectionPool`, branch on `user != null` and drop the password when there is none, so the variable would be read and its value thrown away. Trust authentication needs no password, so a user with no password stays legitimate.

### DATABASE-TESTKIT-BUILDER-4 — Naming a setting that the pinned mode ignores is accepted
- **kind:** req
- **depends:** DATABASE-TESTKIT-MODES-5

`jdbcUrlVariable("X")` with `mode(TESTCONTAINERS)` and `containerImage(...)` with `mode(ENVIRONMENT)` are not refused. The line is not "does this run read the setting" but "could any mode read it": drop the pin and the setting is read, so nothing is incoherent, and a fixture whose mode is chosen by a build flag is a legitimate shape that refusing would kill.

### DATABASE-TESTKIT-BUILDER-5 — The builder starts from the framework's defaults
- **kind:** req

Without calls the builder uses `System::getenv` as the lookup, `KekropDatabaseConfig.DEFAULT_NAME` as database name, `KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX` as table-name prefix, `TestDatabaseMode.AUTOMATIC` and `TestcontainersDatabaseProvider.DEFAULT_IMAGE`. An explicitly empty table-name prefix keeps the framework's own meaning of disabling orphan-table dropping.

### DATABASE-TESTKIT-BUILDER-6 — The opened KekropDatabase uses the acquired settings, the caller's name and prefix, framework defaults and schema changes in auto mode
- **kind:** req
- **depends:** DATABASE-TESTKIT-FIXTURE-2, DATABASE-CORE-CONFIG-3, DATABASE-CORE-STRICT-3, DATABASE-CORE-STRICT-7

The `KekropDatabaseConfig` built for each test carries the acquired URL, user and password, the builder's `databaseName` and `tableNamePrefix`, `dialect = null` (so `DialectResolver` auto-selects the one dialect on the consumer's test classpath), `DEFAULT_POOL_SIZE` and `DEFAULT_SCHEMA_DROP_ORPHANS`. `schemaChanges` is explicitly `SchemaChangesMode.AUTO`, never `DEFAULT_SCHEMA_CHANGES`: the fixture opens a throwaway database, which `STRICT`'s consent requirement does not protect, so naming `AUTO` is the explicit opt-in that `STRICT` requires (DATABASE-CORE-STRICT-3), made once in the fixture's own contract.

### DATABASE-TESTKIT-BUILDER-7 — The refusals of build() fall under two rules, and a new one must say which it belongs to
- **kind:** info
- **depends:** DATABASE-TESTKIT-BUILDER-2, DATABASE-TESTKIT-CONTAINERS-11

Rule 1, "no mode could ever honour it": a default with no variable in any of the three pairs, a password with no user, a blank `containerImage`; nothing in any mode can act on these. Rule 2, "no choice was made at all": an image with neither tag nor digest. It is not rule 1: `containerImage("postgres")` is honoured by the `TESTCONTAINERS` mode (docker pulls `:latest`), and it is refused for the opposite reason, that it works and what it works out to is a floating tag nobody picked. A future refusal that fits neither rule is a signal to stop and ask, not to widen either one. The split exists so that every refusal states which rule it follows.

### DATABASE-TESTKIT-BUILDER-8 — @ExtendWith(KekropDatabaseExtension.class) is not supported because it needs a no-argument construction
- **kind:** info

`@ExtendWith(Class)` constructs the extension with no arguments, which is possible only if the database name, the table prefix and the variable names are constants, exactly what the testkit exists to stop them being. Supporting it would reintroduce the problem in the published artifact. The builder is the only way in.
