### DATABASE-HANDLER-CHANGELOG-1 — All violations across the whole schema-changes tree are collected into one KekropDatabaseException
- **kind:** req

The message is `schema-changes validation failed with <n> violation(s):` followed by `\n  - <violation>` lines, each naming the database, file, entry and reason. It reports everything in one pass, scaled from one entity to the whole tree; the parser never throws per file.

### DATABASE-HANDLER-CHANGELOG-2 — A malformed YAML document and an unknown operation kind each fail the build
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1, DATABASE-HANDLER-YAML-4

Syntax-level checks are the parser's job (DATABASE-HANDLER-YAML-4).

### DATABASE-HANDLER-CHANGELOG-3 — A duplicate entry id within one file fails the build
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1

Within `current.yaml` or within one `v<version>.yaml`'s own `entries`: `duplicate entry id '<id>'`.

### DATABASE-HANDLER-CHANGELOG-4 — An after naming a release that does not exist fails the build
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1

`database '<db>', release '<id>': after names unknown release '<parent>'`.

### DATABASE-HANDLER-CHANGELOG-5 — A cycle in after fails the build and is reported as the exact cycle path, a self-reference included
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1, ENGINE-CHAIN-5

`cycle in 'after': B -> C -> B`. The depth-first search prepends every frame it unwinds through, including a non-cyclic prefix that only reaches the cycle (`A -> B -> C -> B` for `A.after=[B], B.after=[C], C.after=[B]`); `trimToActualCycle` cuts it to the suffix starting at the closing id's first occurrence (mirroring ENGINE-CHAIN-5). One cycle is reported per database. A release whose `after` names itself is a single-node cycle.

### DATABASE-HANDLER-CHANGELOG-6 — An entry referencing a table or column absent at that point of history fails the build
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-1, DATABASE-HANDLER-ORACLE-4

`references table '<t>', which does not exist at this point of history` or `references column '<c>' on table '<t>' ...`. A release beyond the root is checked against its parents' own declared `snapshot` (merged by union when several), trusted directly and never recomputed from that release's entries; `current.yaml` is checked against the union of the declared snapshots of the database's heads; entries apply in order, `java` entries and `change-type` only needing the column to exist. The walk is within the change log's own DAG, never against the live `@Table` model (that is the oracle's job, DATABASE-HANDLER-ORACLE-4).

### DATABASE-HANDLER-CHANGELOG-7 — A root release, and current.yaml with no release yet, are accepted permissively and unchecked
- **kind:** info
- **depends:** DATABASE-HANDLER-CHANGELOG-6, DATABASE-CORE-STRICT-2

A known, recorded limitation: they have no declared snapshot to check against. Checking against an empty schema would reject essentially every legitimate root release, because a non-destructive change on a schema with no history requires no entry (DATABASE-CORE-STRICT-2), so a root release's entries are destructive changes against tables that existed before the change log began, information only the `@Table` model has.

### DATABASE-HANDLER-CHANGELOG-8 — A rename onto an existing column or table name and an add-column of an existing column fail the build
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-6

`<column or table> '<name>' already exists at this point of history`, checked before the simulated schema is mutated. Without it a rename onto an existing column silently collapsed two columns into one set entry and a table rename overwrote the target's tracked columns.

### DATABASE-HANDLER-CHANGELOG-9 — One ChangeLog_<sanitized database name> class per database is baked into org.kekrop.database.generated.changelog
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-2, DATABASE-CORE-RUNNER-13

It implements `ChangeLogRegistrar` by qualified name only, and its `registerAll()` builds one `new ChangeLog(name, heads, releases, current)` and calls `ChangeLogRegistry.register(...)`. The suffix replaces every character that is not a Java identifier part with `_` and prefixes `_` when the first character cannot start an identifier; two database names sanitizing to one suffix (`my-db` and `my_db`) are an accepted, unhandled edge case. The database name is known up front because the whole tree is listed in one call, so unlike the per-entity registrar no per-entity workaround is needed.

### DATABASE-HANDLER-CHANGELOG-10 — The heads of a database are every release id that no other release names in after, sorted
- **kind:** req
- **depends:** DATABASE-HANDLER-CHANGELOG-9

`ChangeLogYamlDatabase.heads()` is the one implementation shared by the validator, the oracle, the codegen and the sealing action. A hotfix branch (two releases sealed independently on one root) and a merged history (a release sealed with two `after` parents) validate and bake.

### DATABASE-HANDLER-CHANGELOG-11 — A constructor argument typed to a sealed interface needs an explicit widening cast, or the write-back descriptor mismatches
- **kind:** info
- **depends:** DATABASE-HANDLER-CHANGELOG-9, DATABASE-HANDLER-YAML-13, DATABASE-HANDLER-YAML-7, ENGINE-CONSTRUCTOR-13

For `ChangeLogOperation` and `ChangeLogOperation.Fill` the concrete member-type expression the codegen builds must be cast to the interface; an unwidened argument mismatches the real constructor descriptor at write-back (`ClasspathConstructorResolver`, ENGINE-CONSTRUCTOR-13). It is the same load-bearing cast the `(String) null` slots document, applied to a non-null value. A `Fill.Constant` is built from a value of the column's own Java type (`Integer` for `INT`, `Boolean` for `BOOL`, `String` for `STRING` and `TEXT`, `java.util.UUID` for `UUID`, `Long` for `LONG`, DATABASE-HANDLER-YAML-7, DATABASE-HANDLER-YAML-13), so that the runtime type check of the column accepts it; the widening cast applies to each of them.

### DATABASE-HANDLER-CHANGELOG-12 — The generated registrars are listed in META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar, sorted, one registration per run
- **kind:** req

`SchemaChangeLogGenerator.generateAll` sorts every generated registrar's qualified name and registers the file once through `Context#registerResource`, content `<name>\n` joined, the accumulate-then-register-once shape of that method. It reads the path back first (`Context#readResource`) and skips the registration when the file already holds byte-identical content. A real `ServiceLoader.load` call then discovers the registrar, not only direct reflective instantiation. With no schema-changes root nothing is generated and no resource written.

### DATABASE-HANDLER-CHANGELOG-13 — The handler registers the services file itself because the plugin's scanned SPI list does not know ChangeLogRegistrar
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-10

`kekrop-maven-plugin`'s `KekropMojo.SCANNED_SPIS` names four SPIs (MAVEN-PLUGIN-REGISTRAR-10), none of them `ChangeLogRegistrar`. There is no path clash: `RegistrarServiceFileWriter` only emits a file for an SPI named in its list, so the plugin's post-engine step never reads or writes this path.

### DATABASE-HANDLER-CHANGELOG-14 — A second unclean engine run over an unchanged tree succeeds, regenerates the registrar class and leaves the services file intact
- **kind:** req
- **depends:** ENGINE-MANIFEST-2, ENGINE-MANIFEST-3

`kekrop-engine` recognizes a colliding class or resource path as this same engine's own earlier output through its persisted manifest and lets it through (ENGINE-MANIFEST-2, ENGINE-MANIFEST-3), so the registrar class is regenerated and the services file stays intact. This module's generator needs no special handling.

### DATABASE-HANDLER-CHANGELOG-16 — TableHandler.runComplete runs the schema-evolution scan and the oracle once per run, even with no @Table entity in the build
- **kind:** req

`runComplete` calls `ForgottenEntryOracle.checkAll`, which calls `SchemaChangeLogGenerator.generateAll` (returning the parsed databases) and checks each against the model the run accumulated. A database whose migration story is entirely change-log-driven therefore still triggers it. A genuine schema-changes violation, a cycle in `after` for instance, fails the whole real engine run and not only the unit-level validator.

### DATABASE-HANDLER-CHANGELOG-18 — The reader abstraction treats absence as data and serves both build time and release time
- **kind:** info
- **depends:** DATABASE-HANDLER-CHANGELOG-16, ENGINE-RESOURCE-18

`ChangeLogSource.read` answers `null` for a missing path or a directory, `list` answers sorted bare names or an empty list; `ofContext(Context)` reads relative to `classesDir` and `ofDirectory(Path)` relative to the project's source resources, so one parser serves both. A genuine I/O failure still reaches the caller, as an `EngineException` from the context adapter and an `UncheckedIOException` from the filesystem one (ENGINE-RESOURCE-18).
