### DATABASE-E2E-CONFIG-1 — The loader-app is where the example file and the effective-settings log meet a real multi-artifact classpath
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-9, MAVEN-PLUGIN-CONFIG-1

The oracle for the build-time example file (MAVEN-PLUGIN-CONFIG-1) and the startup effective-settings log. The app declares exactly two config-key descriptors on its runtime classpath, `kekrop-database-core`'s `database.*` and `kekrop-monitor`'s `monitor.*`, so it is also the standing proof that neither mechanism leaks a key of a module the rig does not depend on (for example `kekrop-web-core`'s `web.*`). `app/pom.xml`'s `kekrop-config-example` execution, bound to `process-classes` like `kekrop-generate`, produces `target/kekrop.properties.example` before the failsafe suite runs; `app/src/test/resources/kekrop.properties` and the failsafe `environmentVariables` exercise all three precedence steps (environment, file, default) on one classpath, which a unit test in `kekrop-lifecycle` driving hand-built maps cannot.

### DATABASE-E2E-CONFIG-2 — The rig's build emits an example file carrying exactly the nine database keys and the three monitor keys under two module headers
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-1, DATABASE-CORE-CONFIG-13, DATABASE-CORE-CONFIG-7

`target/kekrop.properties.example` is grouped under exactly the headers `# database` and `# monitor`, with exactly `database.url`, `database.user`, `database.password`, `database.dialect`, `database.name`, `database.table-name-prefix`, `database.pool-size`, `database.schema-drop-orphans`, `database.schema-changes`, `monitor.enabled`, `monitor.port` and `monitor.check-timeout-seconds`. A secret key's real default never appears, not even as a placeholder (`#database.url=` and `#database.password=` are empty), and every non-secret default appears verbatim (`#database.schema-changes=strict`, `#monitor.port=8081`, `#monitor.enabled=true`, `#monitor.check-timeout-seconds=2`).

### DATABASE-E2E-CONFIG-3 — The startup log lists every declared key with its effective value and its source across the three precedence steps
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-1, LIFECYCLE-CONFIGLOG-2, DATABASE-CORE-CONFIG-13, DATABASE-CORE-CONFIG-7

Implemented the same way as LIFECYCLE-CONFIGLOG-1: the same startup log, observed on this rig's real classpath. At `KekropLifecycle.start(...)` the info lines read `config[<module>]: <key> = <value> (<source>)`: `database.pool-size = 7 (environment)` (the failsafe `DATABASE_POOL_SIZE=7`), `database.schema-changes = auto (kekrop.properties)` (the fixture file) and every other declared key `(default)`, among them `database.name = default`, `database.table-name-prefix = kekrop_`, `database.schema-drop-orphans = true`, `monitor.enabled = true`, `monitor.port = 8081` and `monitor.check-timeout-seconds = 2`.

### DATABASE-E2E-CONFIG-4 — Secret keys are masked as **** in every captured log line and the real value never appears
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-3, DATABASE-E2E-CONFIG-3

`database.url` and `database.password`, both flagged secret and given real-looking values by the `kekrop.properties` fixture, appear as `config[database]: database.url = **** (kekrop.properties)` and the same for the password. Across every captured line, info and warn channels both, the secret values never appear, masked or not.

### DATABASE-E2E-CONFIG-5 — A misspelled key in the file warns naming the file and the key and startup still succeeds
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-5, DATABASE-E2E-CONFIG-3

The fixture's `monitor.check-timeot-seconds` (a typo of `monitor.check-timeout-seconds`) produces a warning containing "unknown key 'monitor.check-timeot-seconds'", `kekrop.properties` and "declared by no module", and startup completes: `LoaderConsumerModule.initCount()` is `1`.
