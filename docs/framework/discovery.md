### FRAMEWORK-DISCOVERY-4 — The user wires a feature in two places, split by lifetime
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-2, FRAMEWORK-DISCOVERY-6, FRAMEWORK-DISCOVERY-11, MAVEN-PLUGIN-DISCOVERY-21

The `kekrop-<feature>` lib goes into the project's `<dependencies>` and ships into the app. The `kekrop-<feature>-handler` goes into the `<dependencies>` of the `kekrop-maven-plugin` declaration, so it is visible only to the plugin at build time and never ships. The plugin puts nothing on the app classpath. A lib that ships a handler descriptor (FRAMEWORK-DISCOVERY-6) needs just the lib dependency, which is the case of every boxed feature (FRAMEWORK-DISCOVERY-11); a user's own feature whose lib ships no descriptor writes its `*-handler` into the plugin's `<dependencies>`. That manual wiring stays supported for every feature, also beside a descriptor (MAVEN-PLUGIN-DISCOVERY-21). Even with a descriptor the project declares `kekrop-maven-plugin` once.

### FRAMEWORK-DISCOVERY-5 — Under Maven the engine's class loader layers plugin realm, handler layer and project classpath, parent first
- **kind:** info
- **depends:** ENGINE-DISCOVERY-1

The loader handed to the engine delegates parent-first through: the plugin realm (engine, bytecode, model, the `Handler` interface), then a handler layer (the handler artifacts found through project-dependency descriptors, resolved by the Maven artifact resolver), then the project compile classpath (`target/classes` and every compile-scope dependency) as the leaf. Parent-first delegation gives one class identity for `Handler` and the engine types, so a handler's own transitive copies are harmless duplicates and `ServiceLoader` raises no `ClassCastException`. Build-time codegen stays off the application runtime classpath.

### FRAMEWORK-DISCOVERY-6 — A lib can point to its handler with a data-only descriptor, so one dependency suffices
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-5, MAVEN-PLUGIN-DISCOVERY-4, MAVEN-PLUGIN-DISCOVERY-8, MAVEN-PLUGIN-DISCOVERY-17

A lib jar may carry `META-INF/kekrop/handler.properties` naming its handler's `groupId:artifactId:version`. The plugin reads project-dependency jars as data, never building a class loader from them, then resolves each listed handler (and its transitives) into the handler layer for the build only. A jar without a descriptor is skipped, a malformed descriptor or an unresolvable handler fails the build, and a framework handler whose version differs from the plugin's fails the build before resolution, for every goal that builds the handler layer (`generate`, `generate-test`, `seal-schema-changes`). The descriptor and its stamped version are MAVEN-PLUGIN-DISCOVERY-4, the malformed case is MAVEN-PLUGIN-DISCOVERY-8, the version check is MAVEN-PLUGIN-DISCOVERY-17.

### FRAMEWORK-DISCOVERY-7 — The descriptor link is data rather than a dependency, which keeps the anti-leak guarantee
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6

The link from lib to handler is a text entry, not a Maven dependency, so there is no graph edge for the heavy handler to leak through into the app. The version is stamped by the build rather than typed by hand, so lib and handler cannot drift apart. The plugin resolves only from the build's own repositories, and only handlers named by lib modules the project already depends on.

### FRAMEWORK-DISCOVERY-8 — There is no separate kekrop-spi module: a user's own handler depends on the whole kekrop-engine
- **kind:** info

A user's handler module depends on `kekrop-engine` (for `Handler` and `Context`) and is wired into the plugin's `<dependencies>` like a boxed one. No lightweight `kekrop-spi` module holding only `Handler` and `Context` exists. `kekrop-api` is a different thing: it carries the `@KekropTrigger` marker, not the SPI.

### FRAMEWORK-DISCOVERY-9 — There is no handler SPI version check, and keeping handler and plugin versions aligned is the handler author's responsibility
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-8

The code has no check of a handler's `Handler`/`Context` version against the plugin's. Without a separate SPI module (FRAMEWORK-DISCOVERY-8) a handler depends on the whole `kekrop-engine`, so such a check could only compare the whole engine version. A handler compiled against a different `Handler`/`Context` than the plugin brings may fail the build with a raw linkage error (`NoSuchMethodError` and the like), with no Kekrop-specific message. Keeping the handler's compile-time version aligned with the plugin's is the handler author's responsibility.

### FRAMEWORK-DISCOVERY-10 — A module jar can declare its configuration keys in a data-only descriptor, parallel to the handler descriptor
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6, LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-CONFIGLOG-1, MAVEN-PLUGIN-CONFIG-1

A runtime module jar may carry `META-INF/kekrop/config-descriptor.properties`, declaring each configuration key the module reads (LIFECYCLE-DESCRIPTOR-1). Like `handler.properties` (FRAMEWORK-DISCOVERY-6) it is a data resource, not a dependency edge, but it serves the runtime and not the handler layer: the startup log of effective settings reads the descriptors on the application classpath (LIFECYCLE-CONFIGLOG-1) and the `config-example` goal reads them at build time (MAVEN-PLUGIN-CONFIG-1).

### FRAMEWORK-DISCOVERY-11 — Every boxed feature lib ships a handler descriptor, so one dependency and one plugin declaration build the feature
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6, DATABASE-STRUCTURE-3, WEB-HANDLER-CLASSPATH-5, SCHEDULER-HANDLER-DISCOVERY-3, REFERENCE-HANDLER-WIRING-1, LOGGER-HANDLER-DISCOVERY-5, PAGING-STRUCTURE-1

`kekrop-database`, `kekrop-web`, `kekrop-scheduler`, `kekrop-reference` and `kekrop-logger` each carry a descriptor naming their own handler. A leaf that several features share, such as `kekrop-paging`, ships none, so depending on it pulls no handler into a build (PAGING-STRUCTURE-1). A consumer therefore declares `kekrop-maven-plugin` once and one dependency per feature, with nothing under the plugin's `<dependencies>`.

### FRAMEWORK-DISCOVERY-12 — A reactor module built with the plugin resolves the boxed handlers through descriptors, and the reactor builds those handlers first
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-11, FRAMEWORK-DISCOVERY-7

A module of the framework's own reactor that is built with `kekrop-maven-plugin`, such as `kekrop-mail`, lists no boxed handler under the plugin and finds the handlers of its dependencies through their descriptors, as a consumer does. Because the descriptor is data and not a dependency edge (FRAMEWORK-DISCOVERY-7), such a module declares a `test`-scope dependency on each handler its dependencies' descriptors name (`kekrop-mail`: `kekrop-database-handler` and `kekrop-logger-handler`), which orders the reactor to build the handler first and ships nothing. A module that does not run the plugin, such as `kekrop-web-idempotency`, needs none. The sandboxes of `kekrop-logger-handler` live in `kekrop-maven-plugin`, because an edge from the plugin to that handler is needed and the handler's own sandboxes would close a dependency cycle through the plugin. A build from an empty local repository finds every handler in the reactor.
