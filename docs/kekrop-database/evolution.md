### DATABASE-EVOLUTION-1 — The user-facing schema-evolution contract is the data-preserving change log with strict reconciliation
- **kind:** info
- **depends:** DATABASE-CORE-STRICT-1, DATABASE-CORE-RUNNER-1, DATABASE-HANDLER-YAML-1, DATABASE-HANDLER-ORACLE-5, DATABASE-HANDLER-SEAL-4

The user-facing contract is a data-preserving declarative change log with strict reconciliation. This module holds the user-facing half. The core rule and the `strict`/`auto` reconciliation modes are DATABASE-CORE-STRICT-1 onward, the runtime mechanics DATABASE-CORE-RUNNER-1 onward; the build-time half (reading, validation, the forgotten-entry oracle, sealing) is DATABASE-HANDLER-YAML-1, DATABASE-HANDLER-ORACLE-5 and DATABASE-HANDLER-SEAL-4.

### DATABASE-EVOLUTION-2 — The config key database.schema-changes is strict or auto with strict as the default
- **kind:** info
- **depends:** DATABASE-EVOLUTION-1, DATABASE-CORE-CONFIG-7, DATABASE-CORE-CONFIG-8

Values `strict` and `auto` (environment variable `DATABASE_SCHEMA_CHANGES`), default `strict`. `auto` reconciles and drops what the entities no longer declare, for throw-away databases. In `strict`, a planned destructive change with no covering entry fails `open(...)`, naming what is missing and suggesting the exact entry text. An unrecognised value fails config loading naming the allowed values (the `pool-size` and `schema-drop-orphans` fail-fast precedent). The loading is DATABASE-CORE-CONFIG-7 and DATABASE-CORE-CONFIG-8.

### DATABASE-EVOLUTION-3 — The change log lives per database in current.yaml and one sealed v-version.yaml file per release
- **kind:** info
- **depends:** DATABASE-EVOLUTION-1, DATABASE-HANDLER-YAML-1, DATABASE-HANDLER-SEAL-4, DATABASE-HANDLER-MODEL-4

Location: `src/main/resources/kekrop/schema-changes/<database name>/` in the module that assembles the final application. `current.yaml` is freely editable and holds the entries prepared for the next release; `v<version>.yaml` is one sealed file per release, kept forever. There is one change log per database, not per Maven module: entities from several modules of one application are simply parts of that database's model, at build time too: the assembling module's build checks and seals the model merged from its own entities and the descriptions its dependency modules publish (DATABASE-HANDLER-MODEL-4). Entries name tables and columns by their physical names, the table-name prefix included.

### DATABASE-EVOLUTION-4 — mvn kekrop:seal-schema-changes seals the release and is never bound to a lifecycle phase
- **kind:** info
- **depends:** DATABASE-EVOLUTION-3, DATABASE-HANDLER-SEAL-1, DATABASE-HANDLER-SEAL-5, MAVEN-PLUGIN-RELEASE-1, DATABASE-HANDLER-YAML-1, DATABASE-HANDLER-SEAL-4

Run once, in the consumer's own release step, after the version is set to a non-`SNAPSHOT` value and before the release commit. It is never bound to a lifecycle phase, since an ordinary `mvn verify` must never rewrite a file under `src/`. It seals `current.yaml` into `v<version>.yaml`, computing `after`, the schema snapshot and the checksum automatically; nobody types any of the three by hand. The sealing action is DATABASE-HANDLER-SEAL-1 to DATABASE-HANDLER-SEAL-5, the goal itself (feature-agnostic) MAVEN-PLUGIN-RELEASE-1.

### DATABASE-EVOLUTION-5 — SchemaChange is the escape hatch for a data conversion no declarative operation expresses
- **kind:** req
- **depends:** DATABASE-CORE-JAVAENTRY-1

`SchemaChange` is the escape hatch for a data conversion no declarative change-log operation expresses: the user implements it, and the implementing class needs a public no-arg constructor and is instantiated fresh every time its entry runs (DATABASE-CORE-JAVAENTRY-1).

### DATABASE-EVOLUTION-7 — A released Java-class entry's class must never change behaviour and this is a convention only
- **kind:** info
- **depends:** DATABASE-EVOLUTION-5, DATABASE-CORE-JAVAENTRY-4

A Java-class entry's checksum covers only the fully-qualified class name, because the class body cannot be hashed at runtime. A project that must change the effect after release adds a NEW entry (the change log is forward-only). This is enforced by convention and code review, not mechanically by this framework. Detail and the `affects` declaration: DATABASE-CORE-JAVAENTRY-4.
