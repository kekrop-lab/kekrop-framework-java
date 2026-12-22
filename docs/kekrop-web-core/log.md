### WEB-CORE-LOG-1 — The module logs through KekropLogger, with one logger per class, and has no log type of its own
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1

Every class of `kekrop-web-core` that logs obtains its logger with `KekropLogger.getLogger(Class)`. The module declares no log interface and no console log, and no public method (`KekropWeb.start(config)`, `KekropWeb.prepare(config)`) takes a log as a parameter: the application's logging backend alone decides where the lines go.
