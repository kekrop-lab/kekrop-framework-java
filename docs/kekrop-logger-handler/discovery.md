### LOGGER-HANDLER-DISCOVERY-1 — LoggableHandler owns the Loggable annotation and declares no ordering constraint
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-3, ENGINE-SPI-2

`handles()` returns `Loggable.class`, which no other handler may return; `after()` returns the SPI default, an empty set.

### LOGGER-HANDLER-DISCOVERY-2 — The handler is found by ServiceLoader through a service file generated at compile time
- **kind:** req
- **depends:** FRAMEWORK-PAIRS-4

`LoggableHandler` carries a single `@AutoService(Handler.class)`; Google Auto Service's annotation processor writes `META-INF/services/org.kekrop.engine.Handler` into the module's output, so `ServiceLoader.load(Handler.class)` lists it. The service file is generated, never hand-written, so the `@AutoService` declaration stays the one source of truth and the file cannot drift from it.

### LOGGER-HANDLER-DISCOVERY-4 — The Auto Service processor is requested explicitly and kept off the handler's classpath
- **kind:** info
- **depends:** LOGGER-HANDLER-DISCOVERY-2

JDK 23 and later no longer run classpath-only annotation processors implicitly, so the module pom requests the processor through `maven-compiler-plugin`'s `annotationProcessorPaths` (the `auto-service` artifact). Only the CLASS-retention marker `auto-service-annotations` is a compile dependency, with `provided` scope, so the processor and its transitive `guava` never leak onto the handler classpath.

### LOGGER-HANDLER-DISCOVERY-5 — The kekrop-logger jar ships a handler descriptor naming kekrop-logger-handler, so one dependency suffices
- **kind:** req
- **depends:** LOGGER-HANDLER-DISCOVERY-2, FRAMEWORK-DISCOVERY-6, DATABASE-STRUCTURE-3, MAVEN-PLUGIN-DISCOVERY-21, MAVEN-PLUGIN-DISCOVERY-22, LIFECYCLE-STRUCTURE-1

The jar carries `META-INF/kekrop/handler.properties` with the single key `handler` set to `org.kekrop.framework:kekrop-logger-handler:` plus the build's `${project.version}`, in the form of DATABASE-STRUCTURE-3. A project that depends on `kekrop-logger` and declares `kekrop-maven-plugin` with no handler under the plugin's `<dependencies>` has its `@Loggable` classes rewritten; listing the handler there as well gives the same build (MAVEN-PLUGIN-DISCOVERY-21). `kekrop-lifecycle` depends on `kekrop-logger` (LIFECYCLE-STRUCTURE-1), so the descriptor reaches nearly every consumer transitively, with no effect on a build that never uses `@Loggable` (MAVEN-PLUGIN-DISCOVERY-22).
