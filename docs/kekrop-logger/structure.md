### LOGGER-STRUCTURE-2 — The module depends on no framework module except the kekrop-api marker
- **kind:** info
- **depends:** LOGGER-STRUCTURE-4, FRAMEWORK-PAIRS-1, API-DEPENDENCY-3, LOGGER-FACADE-2, LOGGER-HANDLER-DISCOVERY-5

It has no dependency on `kekrop-engine`, `kekrop-bytecode` or `kekrop-model`, and no build-time behaviour of its own beyond the data-only handler descriptor (LOGGER-HANDLER-DISCOVERY-5). Its only framework dependency is the zero-behaviour `kekrop-api` marker that supplies `@KekropTrigger`, as FRAMEWORK-PAIRS-1 requires of a feature's runtime half. SLF4J and Log4j2 are reached by reflection and are never compile dependencies (LOGGER-FACADE-2).

### LOGGER-STRUCTURE-3 — EngineLog, KekropLogger and the @Loggable feature are three different loggers and must not be confused
- **kind:** info
- **depends:** ENGINE-LOGGING-1

`EngineLog` is the build-time operational log in `kekrop-engine` and never ships to the app (ENGINE-LOGGING-1). `KekropLogger` is the app's runtime logger, in this module. The `@Loggable` feature is what generates the calls to `KekropLogger`.

### LOGGER-STRUCTURE-4 — The module lives under the root package org.kekrop.logger and ships into the application
- **kind:** info

Root package: `org.kekrop.logger`. Scope: the `@Loggable` feature annotation and the runtime logging facade that the generated code calls. The module reaches the user's application at runtime; the codegen half is `kekrop-logger-handler`.
