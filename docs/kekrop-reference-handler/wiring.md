### REFERENCE-HANDLER-WIRING-1 — The kekrop-reference jar ships a handler descriptor naming kekrop-reference-handler, so one dependency suffices
- **kind:** req
- **depends:** FRAMEWORK-DISCOVERY-6, DATABASE-STRUCTURE-3, MAVEN-PLUGIN-DISCOVERY-21

The jar carries `META-INF/kekrop/handler.properties` with the single key `handler` set to `org.kekrop.framework:kekrop-reference-handler:` plus the build's `${project.version}`, in the form of DATABASE-STRUCTURE-3. A project that depends on `kekrop-reference` and declares `kekrop-maven-plugin` with no handler under the plugin's `<dependencies>` has the registrations of its `@ReferenceData` enums generated; listing the handler there as well gives the same build (MAVEN-PLUGIN-DISCOVERY-21). The descriptor names no other handler.

### REFERENCE-HANDLER-WIRING-2 — The handler reaches the plugin's handler layer, never the application
- **kind:** info
- **depends:** REFERENCE-HANDLER-WIRING-1, FRAMEWORK-DISCOVERY-4, FRAMEWORK-PAIRS-4, MAVEN-PLUGIN-DISCOVERY-21

A module that declares a `@ReferenceData` enum depends on `kekrop-reference`, so the plugin resolves `kekrop-reference-handler` itself through the descriptor and the user adds nothing under the plugin's `<dependencies>`. Listing it there by hand stays supported (MAVEN-PLUGIN-DISCOVERY-21). The plugin discovers it through `ServiceLoader` like every other handler (FRAMEWORK-PAIRS-4).

### REFERENCE-HANDLER-WIRING-3 — The handler depends on the engine, the model and kekrop-reference, never the reverse
- **kind:** info
- **depends:** REFERENCE-HANDLER-WIRING-2, FRAMEWORK-MODULES-1, REFERENCE-HANDLER-ENDTOEND-3

`kekrop-engine` (for `Handler` and `Context`), `kekrop-model` (to build the generated class) and its own lib `kekrop-reference` (for `@ReferenceData` and the `ReferenceRegistration` name). It is build-time only and never ships into the application runtime (REFERENCE-HANDLER-ENDTOEND-3).
