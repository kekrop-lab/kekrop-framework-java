### DATABASE-HANDLER-MODEL-1 — A module that declares at least one @Table entity publishes a generated description of its table shapes in its packaged output
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-2

The description is the resource `META-INF/kekrop/database-tables.yaml`, written by the module's own generate run into its compiled output, so it ships in the module's jar beside its classes. It records, for every valid entity of the run, the shape that DATABASE-HANDLER-ORACLE-2 records: columns, indexes and foreign keys. A module without a `@Table` entity publishes none. Nothing in it is written by hand; a consumer creates no file for it.

### DATABASE-HANDLER-MODEL-2 — The published description is deterministic and carries logical, prefix-free table names
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-1, DATABASE-HANDLER-ORACLE-9

Two builds of an unchanged module produce byte-identical descriptions, whatever the engine's per-run entity order. Tables are keyed by their logical name without the table-name prefix: the prefix belongs to the assembling application, which applies its own (DATABASE-HANDLER-ORACLE-9), as the runtime does. A foreign key refers to its target table by the same logical name.

### DATABASE-HANDLER-MODEL-3 — The description disappears from the build output when the module's last @Table entity is gone
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-1, MAVEN-PLUGIN-REGISTRAR-5

After an incremental build (no `clean`) of a module whose last `@Table` entity was deleted, the output holds no description, so the jar published from it never advertises tables the module no longer has. A module that still has an entity gets its description rewritten to the current shape. The Maven plugin removes the description together with the stale entity-registrar services file (MAVEN-PLUGIN-REGISTRAR-5).

### DATABASE-HANDLER-MODEL-4 — The build-time model is the module's own entities merged with the descriptions of all its dependency modules on the project classpath
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-1, DATABASE-HANDLER-MODEL-2, DATABASE-HANDLER-ORACLE-9, DATABASE-HANDLER-ORACLE-2

Every generate run merges the model of its own run (DATABASE-HANDLER-ORACLE-2) with each description found on the project classpath, applying the assembling module's own table-name prefix (DATABASE-HANDLER-ORACLE-9) to the dependencies' logical names. A module with no dependency description builds exactly the model of its own entities. The module that holds a database's change log needs no entity of its own for the merged model to be complete.

### DATABASE-HANDLER-MODEL-5 — The same physical table coming from two origins fails the build naming both origins
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-4

When two entities of the merged model resolve to one physical table (the module's own entity and a dependency's, or two dependencies'), the build fails. The failure names the physical table and both origins, an origin being the module's own entity or the dependency artifact that published the table. It is the build-time twin of the runtime duplicate-table check; the build never keeps one table and silently drops the other.

### DATABASE-HANDLER-MODEL-6 — A dependency that ships entity registrars but no description fails the build naming the artifact and the fix
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-4, DATABASE-CORE-REGISTRY-11

A dependency on the project classpath that registers a `KekropEntityRegistrar` service (DATABASE-CORE-REGISTRY-11) but carries no description was built by a framework version that did not publish one. The build fails, naming that artifact and the fix: rebuild it with the current framework version. A description that cannot be parsed into table shapes fails the build the same way, naming the dependency and the same fix. It is never skipped: a skipped dependency would leave the merged model without its tables and make every check against it vacuous.

### DATABASE-HANDLER-MODEL-7 — The build does not derive table shapes from dependency class files and does not load or run dependency registrars
- **kind:** info
- **depends:** DATABASE-HANDLER-MODEL-4

The only source of a dependency's table shapes at build time is its published description. Scanning dependency class files for `@Table` would derive the shape a second time outside the module that owns it, and loading or executing a dependency's registrars would run application code during the build; the system does neither.
