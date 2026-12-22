### MAVEN-PLUGIN-REGISTRAR-1 — The services-file step lives in the plugin because the engine writes only class files
- **kind:** info

`ServiceLoader` finds a provider through a `META-INF/services/<interface FQN>` resource. `kekrop-engine` writes `.class` files and nothing else (`Context.createClass` has no resource-writing counterpart). The plugin already runs one step later over the same compiled-output folder the engine just rewrote, so it is the only place that respects the Maven-agnostic engine and can emit a resource derived from that output.

### MAVEN-PLUGIN-REGISTRAR-2 — The writer lists every class implementing a scanned SPI, one qualified name per line in sorted order
- **kind:** req

`RegistrarServiceFileWriter.write(outputDirectory, log, spis...)` scans the output directory and, for each SPI with at least one implementor, writes `META-INF/services/<SPI qualified name>` under it. The file lists every implementing class(a module can hold several, one per entity, never just the first), one dotted qualified name per line, sorted lexicographically. A single registrar yields a one-line file. Each written file is reported through an info line carrying the provider count.

### MAVEN-PLUGIN-REGISTRAR-3 — A class that does not implement the SPI is not listed
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-2

A compiled class is listed for an SPI only when its own declared interfaces, read through the Class-File API, contain the SPI's internal name. Classes without it, such as an unrelated class in the same tree, are not listed and, when nothing implements the SPI, no file is written for it.

### MAVEN-PLUGIN-REGISTRAR-4 — A service file is overwritten from the current scan and a rebuild of unchanged sources is byte-identical
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-2

The file is rewritten fresh from this run's scan, never appended to or merged with whatever it held: a stale entry naming a class this run did not generate would surface as a `ServiceConfigurationError` at the consumer's own startup. Running the writer again over unchanged output produces the same bytes (sorted content, no duplicate lines).

### MAVEN-PLUGIN-REGISTRAR-5 — An SPI with no implementor has its stale service file removed, per SPI and never globally
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-2, DATABASE-HANDLER-MODEL-3, DATABASE-HANDLER-MODEL-1

When no class implements an SPI, any `META-INF/services/<SPI>` file a previous, different run left is deleted (the removal is logged) and none is written. The removal is per SPI: a module providing one SPI's registrars and none of another's has the matched file written normally in the same pass while the other SPI's file is absent. A module with no `@Table` entity writes no entity-registrar file at all. A scanned SPI may name one optional companion resource, a path relative to the output folder that a handler generates beside the implementors; it is deleted together with the stale service file when the last implementor is gone, is logged the same way, and is left alone while an implementor remains (DATABASE-HANDLER-MODEL-3). The entity registrar's companion is the table model description (DATABASE-HANDLER-MODEL-1).

### MAVEN-PLUGIN-REGISTRAR-6 — Candidates are read as bytes through the Class-File API and never classloaded, matching only directly declared interfaces
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-2, FRAMEWORK-MATCHING-2

Every `.class` file is read as bytes and inspected with the Class-File API: the plugin's realm is not the application's, and classloading generated, user-adjacent code from the plugin is what the build-time/runtime separation forbids (the invariant `HandlerDescriptorScanner` upholds for descriptors, reading jars as data). `module-info.class` and `package-info.class` are excluded from the walk and never parsed as ordinary classes. Because only the class's own declared interfaces are consulted, a class implementing an SPI through a superclass or a sub-interface is not listed; the generated registrars declare the SPI directly.

### MAVEN-PLUGIN-REGISTRAR-7 — A class is matched by the interface it implements, never by a codegen naming pattern
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-6

The `<Entity>KekropRegistrar` naming is `kekrop-database-handler`'s own codegen detail. Matching structurally on the implemented interface stays correct if that convention ever changes, and costs this module no compile-time dependency on `kekrop-database-core` or `kekrop-web-core`: each SPI name is a plain `String` constant, never a type reference.

### MAVEN-PLUGIN-REGISTRAR-8 — The writer is SPI-agnostic so a second SPI does not copy it
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-2

Copying the writer per SPI would duplicate all four invariants (never classload, match structurally, overwrite never append, sort for determinism) and let them drift. The writer knows no SPI name: every interface arrives as a descriptor pairing its internal and its dotted qualified name, supplied by the caller; the dotted name only names the services file and the log lines.

### MAVEN-PLUGIN-REGISTRAR-9 — The output tree is walked once however many SPIs are scanned
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-8

`write` reads every class file exactly once (one parse each, taking its declared interfaces) and tests that interface set against every requested `Spi` in the same pass, each SPI accumulating its own matches. After the walk each SPI's file is resolved and (re)written or removed independently. An empty `spis` array performs no walk and writes or removes nothing.

### MAVEN-PLUGIN-REGISTRAR-10 — KekropMojo owns the fixed list of scanned SPIs
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-8, MAVEN-PLUGIN-GENERATETEST-4, DATABASE-CORE-REGISTRY-11, WEB-CORE-REGISTRAR-1, SCHEDULER-REGISTRAR-1

`KekropMojo` holds the one list that decides which interfaces earn a services file: a small fixed list in the plugin (the entity registrar of DATABASE-CORE-REGISTRY-11, the route and socket registrars of WEB-CORE-REGISTRAR-1 and the job registrar `org.kekrop.scheduler.KekropJobRegistrar` of SCHEDULER-REGISTRAR-1), never discovered from a handler or any other channel and extended one entry at a time as boxed features need it. Each SPI name is a plain string, copied from the owning module's source, never guessed: a name one character off writes no services file, `ServiceLoader` finds no provider, and the build stays green. `generate-test` reads the same list (MAVEN-PLUGIN-GENERATETEST-4).

### MAVEN-PLUGIN-REGISTRAR-12 — A module declaring every scanned registrar kind gets one services file per SPI from one scan
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-2, MAVEN-PLUGIN-REGISTRAR-10

Scanning a tree that holds an entity registrar, a web route registrar, a socket route registrar and a job registrar in one `write` call produces all four `META-INF/services` files, one per SPI, and a socket route registrar alone, like a job registrar alone, is found and listed.

### MAVEN-PLUGIN-REGISTRAR-13 — The services files are never part of the pristine mechanism
- **kind:** info
- **depends:** MAVEN-PLUGIN-REGISTRAR-4, MAVEN-PLUGIN-PRISTINE-2, MAVEN-PLUGIN-GENERATE-2

A service file is plain build output derived fresh from whatever the engine generated this run. `PristineStore` restores, snapshots and prunes `.class` files only, so the resource is invisible to it in both directions: never restored from a pristine copy, and its presence or absence never feeds the pristine index. The writer is deliberately wired outside the `beforeGenerate`/`afterGenerate` bracket, after it (MAVEN-PLUGIN-GENERATE-2).
