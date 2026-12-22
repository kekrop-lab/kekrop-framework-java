### LOGGER-FACADE-1 — getLogger binds the facade to the name of the given class
- **kind:** req

`KekropLogger.getLogger(Class)` returns a new `KekropLogger` (it does not cache) whose underlying logger is named `clazz.getName()`. The constructor is private; the facade is final.

### LOGGER-FACADE-2 — The backend is resolved once per facade, by reflection, in the order SLF4J with a provider, Log4j2, JUL
- **kind:** info
- **depends:** LOGGER-FACADE-1

The facade tries `org.slf4j.LoggerFactory`, then `org.apache.logging.log4j.LogManager`, then `java.util.logging.Logger`. Detection is by reflection, so no logging framework is a hard dependency. SLF4J counts as a backend only when it has a provider: SLF4J on the classpath without one hands out its no-operation logger, which prints nothing, and the facade then goes on to Log4j2 and, failing that, to `java.util.logging`. A detection step that throws any `Exception` falls through to the next one. The choice is made once per facade, when it is created, and is not revisited.

### LOGGER-FACADE-3 — Without a usable SLF4J (absent, or present with no provider) and without Log4j2 the facade falls back to java.util.logging
- **kind:** req
- **depends:** LOGGER-FACADE-2, LOGGER-LEVEL-2, LOGGER-STRUCTURE-2

SLF4J has no provider when the logger it returns for the class name is the class `org.slf4j.helpers.NOPLogger`, checked by name, so there is no compile dependency on SLF4J (LOGGER-STRUCTURE-2). Any other SLF4J logger, one of a real provider, is used unchanged: a framework line reaches the provider once and is not also published through Log4j2 or `java.util.logging`. With the no-operation logger or no SLF4J, and with no Log4j2, `log(level, msg)` publishes one JUL record on the logger named after the class, at the JUL level of LOGGER-LEVEL-2, so no line is lost for lack of a provider. The record's source class is that logger name, so the default formatter prints the class that logs; no stack walk is added. No SLF4J version is claimed: the module tests run against 2.0.17 only, so the recognition is verified for 2.x and nothing is claimed for 1.7. A failed recognition, including SLF4J returning no logger, counts as a failed detection step and the facade goes on to the next backend.

### LOGGER-FACADE-4 — The shortcut methods log at fixed levels: info at INFO, debug at FINE, warn at WARNING, error at SEVERE
- **kind:** req
- **depends:** LOGGER-LEVEL-1

`info`, `debug`, `warn` and `error` each delegate to `log` with `LogLevel.INFO`, `FINE`, `WARNING` and `SEVERE`.

### LOGGER-FACADE-5 — log passes the message to the backend unchanged
- **kind:** req
- **depends:** LOGGER-FACADE-3

The facade adds no text, prefix or formatting of its own: the record message equals the `msg` argument. The timestamp, level prefix and layout come from the resolved backend, not from Kekrop; the one thing Kekrop sets is the source class of a JUL record (LOGGER-FACADE-3).

### LOGGER-FACADE-6 — A logging call never throws to its caller because of its arguments or a backend failure
- **kind:** req
- **depends:** LOGGER-FACADE-2

Every logging call (`log`, `info`, `debug`, `warn`, `error`, `logEntry`, `logExit`) returns normally when the backend throws and when its arguments are unusable, for example an argument-value array shorter than the argument-name array. Assembling the message runs under the same guard as the call to the backend.

### LOGGER-FACADE-7 — Known limitation: an Error thrown by a backend is not caught by a logging call
- **kind:** info
- **depends:** LOGGER-FACADE-6

The delegates catch `Exception`, not `Throwable`: an `Error` thrown by a backend (for example `StackOverflowError`) is not caught and reaches the caller.

### LOGGER-FACADE-8 — The SLF4J and Log4j2 delegates resolve each level method once and a log call does no reflective lookup
- **kind:** info
- **depends:** LOGGER-FACADE-2, LOGGER-LEVEL-3

The backend logger object is resolved once per facade, and the level method (`error`, `warn`, `info`, `debug` or `trace`, LOGGER-LEVEL-3) is resolved once per backend logger and level and kept. A `log` call on the SLF4J or Log4j2 delegate invokes the kept method and looks nothing up by reflection; the JUL delegate calls the logger directly. The level mapping, the backend selection (LOGGER-FACADE-2) and the message text are the same as without the cache.
