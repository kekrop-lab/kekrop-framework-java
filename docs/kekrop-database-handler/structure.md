### DATABASE-HANDLER-STRUCTURE-1 — The module is the build-time codegen of the database-controller feature and never ships into the app runtime
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-6, FRAMEWORK-OPACITY-3, FRAMEWORK-DISCOVERY-4

Root package `org.kekrop.database.handler` (`TableHandler`, `TableSuperclassHandler`) with the sub-package `changelog` (the schema-evolution reader, validator, codegen, oracle and sealing action). The module depends on `kekrop-engine`, `kekrop-model` and the `kekrop-database` api module (so the annotations it handles are on its classpath), and it is wired into the plugin's own dependencies, not the application's (FRAMEWORK-DISCOVERY-4). It reacts to `@Table` and `@TableSuperclass` and generates, as model AST lowered by the write-side compiler, the mapping glue, the contract-method overrides and the schema-evolution change-log classes (FRAMEWORK-OPACITY-3). It contains no class-file reading or writing code.

### DATABASE-HANDLER-STRUCTURE-2 — Both handlers are registered through @AutoService, own one annotation each and declare no ordering
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-1, FRAMEWORK-PAIRS-4

`TableHandler.handles()` is `Table.class` and `TableSuperclassHandler.handles()` is `TableSuperclass.class`; both `after()` sets are empty. Each is annotated `@AutoService(Handler.class)`, so the plugin finds them through `ServiceLoader` like every other handler (FRAMEWORK-PAIRS-4). The engine's one-annotation, one-handler rule gives each annotation to exactly one handler.

### DATABASE-HANDLER-STRUCTURE-3 — TableHandler walks one class and generates its members when it has no violation
- **kind:** info
- **depends:** DATABASE-HANDLER-STRUCTURE-2, DATABASE-HANDLER-ORACLE-2, DATABASE-HANDLER-CHANGELOG-16

`handle()` walks the handled class's `@Attribute` fields, its declared methods (reserved-name collisions and the three hook annotations), `@Table.indexes()`, its own `KekropEntity` hierarchy and its donor-chain inheritance, collects every violation and throws one addressed `KekropDatabaseException` per entity. On zero violations it generates the mapping glue, the contract-method overrides, the hook glue, and records the entity's table shape for the build-time forgotten-entry check (DATABASE-HANDLER-ORACLE-2). `runComplete` then runs the schema-evolution check once per run (DATABASE-HANDLER-CHANGELOG-16).

### DATABASE-HANDLER-STRUCTURE-4 — TableSuperclassHandler weaves a donor and never creates a class
- **kind:** info
- **depends:** DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-DONOR-6

A donor class (`@TableSuperclass`) is not an entity: no table, no `TableMeta`, no `EntityAccess` shell, no registrar. The handler validates the donor's own `@Attribute` fields (reusing `TableHandler.validateAttribute`), its hooks and its own `indexes()`, then, on zero violations, adds its own `protected` chain members through `Context.editClass()` and never calls `Context.createClass(String)`.

### DATABASE-HANDLER-STRUCTURE-6 — The schema-evolution code lives in the changelog sub-package with a small public surface
- **kind:** info

The schema-evolution code lives in the `changelog` sub-package. `SchemaChangeLogGenerator.generateAll` is dispatched from `TableHandler.runComplete` and is not a `Handler` of its own, `ForgottenEntryOracle.checkAll` is the oracle entry point and `SchemaChangesSealAction` (`@AutoService(ReleaseAction.class)`) the release action. `ColumnShape` and `SnapshotTable` are public so `TableHandler` in the parent package can hold them without a drifting mirror.

### DATABASE-HANDLER-STRUCTURE-7 — The main sources never depend on kekrop-database-core, and generated code names its runtime types by qualified name
- **kind:** req

The module depends on `kekrop-database-core` at test scope only. Every runtime type the generated code references is built as a qualified-name type reference, never a compile dependency, so no main class imports `org.kekrop.database.core`.
