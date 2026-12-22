### DATABASE-E2E-SEEDING-1 — The module's pom.xml declares seven test-scope reactor edges purely to order the build and feed the invoker
- **kind:** info

`kekrop-maven-plugin`, `kekrop-database-handler`, `kekrop-logger-handler` (reached through the descriptor of `kekrop-logger`), `kekrop-database`, `kekrop-database-core`, `kekrop-database-postgres` and `kekrop-monitor` are `test`-scope dependencies of the module, which has no compile dependency of its own. They exist only to make `-am` build and order every artifact the sandboxes need and to let the invoker `install` execution's dependency walk see them; none ships anywhere. The `kekrop-monitor` edge is there for `loader-app`'s runtime dependency on it, never because the module itself uses it.

### DATABASE-E2E-SEEDING-2 — The same seven artifacts are listed in extraArtifacts because the invoker install walk does not follow test-scope edges
- **kind:** info
- **depends:** MAVEN-PLUGIN-TESTING-4

The invoker `install` goal mirrors what `mvn install` would do for the module and so does not follow test-scope edges; `extraArtifacts` lists `kekrop-database`, `kekrop-database-core`, `kekrop-database-postgres`, `kekrop-database-handler`, `kekrop-logger-handler`, `kekrop-maven-plugin` (type `maven-plugin`) and `kekrop-monitor`. Each is resolved with its transitive dependencies in runtime scope (the plugin's documented contract), so the plugin and the handler also seed their `kekrop-engine`, `kekrop-model`, `kekrop-bytecode` and `kekrop-api` closure into the isolated `target/it-repo`. `kekrop-lifecycle` needs no entry of its own: it arrives through `kekrop-database-core`'s compile dependency. The same pattern is used for the plugin's own test-scope edges (MAVEN-PLUGIN-TESTING-4).

### DATABASE-E2E-SEEDING-3 — The PostgreSQL driver arrives transitively through kekrop-database-postgres and is not declared by a sandbox
- **kind:** info
- **depends:** DATABASE-E2E-SEEDING-2

`kekrop-database-postgres` owns the driver, runtime-scoped, so no sandbox declares `org.postgresql:postgresql`; it proves the transitive story an end user actually gets. The driver is an ordinary Maven Central artifact and not a reactor member, so it resolves normally from Central and needs no `extraArtifacts` entry.

### DATABASE-E2E-SEEDING-4 — The invoker plugin runs install and run in one execution over src/it into an isolated repository
- **kind:** info
- **depends:** DATABASE-E2E-SEEDING-2, DATABASE-E2E-SANDBOX-5, DATABASE-E2E-SANDBOX-11

`maven-invoker-plugin` 3.9.0 (the `maven.invoker.plugin.version` property, the same pin as `kekrop-maven-plugin`) has `projectsDirectory` `src/it`, `cloneProjectsTo` `target/it`, `localRepositoryPath` `target/it-repo` `streamLogs` and the `verify` post-build hook (DATABASE-E2E-SANDBOX-11); execution `acceptance` binds the `install` and `run` goals. `<goals>` is deliberately unset in the pom, because each sandbox's `invoker.properties` carries its own (DATABASE-E2E-SANDBOX-5). The invoker discovers and processes every project under `src/it`, including each module of a nested reactor.
