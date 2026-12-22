### SCHEDULER-HANDLER-STRUCTURE-1 — The module lives under org.kekrop.scheduler.handler and is build-time only
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, SCHEDULER-STRUCTURE-1

Root package: `org.kekrop.scheduler.handler`. Scope: the `Handler` owning `@Every`, which checks every annotated method and generates the job registrars. It depends on `kekrop-engine` (the `Handler` and `Context` SPI) and on its sibling `kekrop-scheduler` (the lib holding the annotation it `handles()` and the registrar SPI the generated classes implement); it never reaches the application runtime.

### SCHEDULER-HANDLER-STRUCTURE-2 — The module is discovered by the plugin from its own dependencies, never from the application classpath
- **kind:** info
- **depends:** SCHEDULER-HANDLER-STRUCTURE-1, FRAMEWORK-PAIRS-2, SCHEDULER-HANDLER-DISCOVERY-3

The build plugin loads the module into its handler layer, resolved through the descriptor of `kekrop-scheduler` (SCHEDULER-HANDLER-DISCOVERY-3) or listed by hand under its own dependencies, like the other `-handler` modules. The generated registrars are what ship into the application; this module does not.

### SCHEDULER-HANDLER-STRUCTURE-3 — The module logs only through EngineLog
- **kind:** info
- **depends:** SCHEDULER-HANDLER-STRUCTURE-1, FRAMEWORK-LOGGING-1

As a build-time `-handler` module it uses `EngineLog` (reached through `Context`) and never `KekropLogger`.
