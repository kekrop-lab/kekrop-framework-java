### LIFECYCLE-LOGGING-1 — The module logs through KekropLogger, with one logger per class, and has no log type of its own
- **kind:** info
- **depends:** LIFECYCLE-STRUCTURE-1, FRAMEWORK-LOGGING-1

Every class of `kekrop-lifecycle` that logs obtains its logger with `KekropLogger.getLogger(Class)`. The module declares no log interface and no console log, and no public method takes a log as a parameter: the application's logging backend alone decides where the lines go (FRAMEWORK-LOGGING-1).

### LIFECYCLE-LOGGING-4 — KekropLogger carries the chain's dropped-target warning, the lifecycle's progress lines and the config lines
- **kind:** info
- **depends:** LIFECYCLE-LOGGING-1, LIFECYCLE-ORDERING-5, LIFECYCLE-STARTUP-18, LIFECYCLE-CLASSPATH-7, LIFECYCLE-CONFIGLOG-2

`KekropModuleChain` routes its dropped `after()` target warning (LIFECYCLE-ORDERING-5) through it; `KekropLifecycle` logs the resolved set, the startup order and the rollback lines through it (LIFECYCLE-STARTUP-18); `KekropConfigSource#load` logs its one resolution line through it (LIFECYCLE-CLASSPATH-7) and `KekropConfigStartupLog` the effective settings (LIFECYCLE-CONFIGLOG-2). `info` lines use `KekropLogger#info` and warnings `KekropLogger#warn`.
