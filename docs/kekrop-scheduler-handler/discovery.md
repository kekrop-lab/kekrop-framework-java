### SCHEDULER-HANDLER-DISCOVERY-1 — The handler owns the Every annotation, matches it by name on declared methods and declares no ordering constraint
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-3, ENGINE-SPI-1, ENGINE-SPI-2, ENGINE-DISPATCH-2, SCHEDULER-ANNOTATION-1

`handles()` returns `org.kekrop.scheduler.Every`, which no other handler may return; `after()` returns the SPI default, an empty set. A class carrying `@Every` only on a method selects the handler and its `handle()` fires; the handler reads the annotated methods and their member values from `Context.triggeringMethods()`.

### SCHEDULER-HANDLER-DISCOVERY-2 — The handler is found by ServiceLoader through a META-INF/services entry
- **kind:** req
- **depends:** FRAMEWORK-PAIRS-4

`ServiceLoader.load(Handler.class)` over the module's output lists the handler, exactly as for a user's own handler module.

### SCHEDULER-HANDLER-DISCOVERY-3 — The kekrop-scheduler jar ships a handler descriptor naming kekrop-scheduler-handler, so one dependency suffices
- **kind:** req
- **depends:** SCHEDULER-HANDLER-DISCOVERY-2, FRAMEWORK-DISCOVERY-6, DATABASE-STRUCTURE-3, MAVEN-PLUGIN-DISCOVERY-21

The jar carries `META-INF/kekrop/handler.properties` with the single key `handler` set to `org.kekrop.framework:kekrop-scheduler-handler:` plus the build's `${project.version}`, in the form of DATABASE-STRUCTURE-3. A project that depends on `kekrop-scheduler` and declares `kekrop-maven-plugin` with no handler under the plugin's `<dependencies>` has the job registrars of its `@Every` methods generated; listing the handler there as well gives the same build (MAVEN-PLUGIN-DISCOVERY-21).
