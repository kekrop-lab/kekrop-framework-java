### DATABASE-CORE-JAVAENTRY-1 — A Java-class entry loads its class from the application class loader and builds a fresh instance per run
- **kind:** req
- **depends:** DATABASE-EVOLUTION-5

`ChangeLogEntry.JavaClassEntry(id, checksum, className, affects)` exposes its fields verbatim. `apply(connection, dialect)` (the dialect is ignored) loads `className` with `Class.forName(className, true, KekropDatabase.class.getClassLoader())` (never the thread context or bootstrap/system loader, the rationale of `KekropDatabase`'s own entity discovery), checks it is assignable to `SchemaChange`, constructs it through `Class#getConstructor()` (public constructors only, so a non-public no-arg constructor is rejected like a missing one) and calls `apply(connection)`. A new instance is built on every genuine call, never cached, since an entry runs at most once per database.

### DATABASE-CORE-JAVAENTRY-2 — Every failure to load or build the class names it and a SchemaChange's SQLException propagates
- **kind:** req
- **depends:** DATABASE-CORE-JAVAENTRY-1

Class not found, not a `SchemaChange`, no public no-arg constructor, or a throwing constructor: `KekropDatabaseException` naming `className`, never a bare `ReflectiveOperationException`. Reached through the ordinary per-entry transaction, a construction failure rolls back exactly like a JDBC failure; a `SQLException` thrown by `apply` propagates to the runner.

### DATABASE-CORE-JAVAENTRY-3 — AffectedColumn requires the column to equal the resulting type's name
- **kind:** req
- **depends:** DATABASE-CORE-JAVAENTRY-5

`AffectedColumn(table, column, resultingType)` throws `KekropDatabaseException` when `column` differs from `resultingType.name()`: the two must never disagree about which column is described (the cross-check `ChangeType` applies between `column` and `to.name()`).

### DATABASE-CORE-JAVAENTRY-4 — The entry's checksum covers only the class name so a released class must never change behaviour
- **kind:** info
- **depends:** DATABASE-CORE-JAVAENTRY-1, DATABASE-EVOLUTION-7

The class body cannot be hashed at runtime, so a behaviour change inside a released entry's class is invisible to the immutability check. This is enforced by convention and code review only (DATABASE-EVOLUTION-7); no bytecode or source hash exists in the pipeline that could catch a violation. The change log is forward-only: a changed effect is a new entry.

### DATABASE-CORE-JAVAENTRY-5 — A Java-class entry declares its schema outcome as a full AttributeMeta because its body is opaque
- **kind:** info

`affects` gives the physical table and column (the prefix included) and the resulting full column shape. Without it the build-time forgotten-entry oracle could not know the entry's schema outcome, since the class is never parsed or executed at build time. `resultingType` is a full `AttributeMeta` (type, length, precision, scale, nullability), the shape `ChangeLogOperation.ChangeType#to` carries, not a bare `ColumnType`: a bare type cannot be told from a length, precision or scale mismatch that the classification must catch. The oracle reads it exactly as it reads a declarative `to`, never by inspecting or running the class.

### DATABASE-CORE-JAVAENTRY-6 — The java YAML key is expected to carry the class and the affects shape
- **kind:** info
- **depends:** DATABASE-CORE-JAVAENTRY-5, DATABASE-HANDLER-YAML-4, DATABASE-HANDLER-YAML-5, DATABASE-HANDLER-ORACLE-5

`{class: <fully-qualified name>, affects: {table, column, type, length, precision, scale, notNull}}`; the handler reads, validates and bakes the key into an instance (DATABASE-HANDLER-YAML-5) and the forgotten-entry oracle consumes `affects` (DATABASE-HANDLER-ORACLE-5).
