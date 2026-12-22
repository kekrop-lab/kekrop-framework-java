### FRAMEWORK-LOGGING-1 — Runtime modules log only through KekropLogger; build-time modules log through EngineLog or the Maven log
- **kind:** info
- **depends:** LOGGER-STRUCTURE-3, LOGGER-FACADE-1

Code that ships into the application (the runtime modules) logs only through `KekropLogger`, one logger per class obtained with `KekropLogger.getLogger(Class)`. Build-time code (`kekrop-engine`, `kekrop-maven-plugin` and the `-handler` modules) logs through `EngineLog` or the Maven log (LOGGER-STRUCTURE-3). A runtime module declares no log interface of its own, and no public method of a runtime module takes a log as a parameter. The application's logging backend alone decides where the output goes (LOGGER-FACADE-1 names the logger per class).

### FRAMEWORK-LOGGING-2 — The reactor build fails when a runtime module's production code logs any other way
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1

The check is the JDK single-file program `build-support/CheckRuntimeLogging.java`, run once over the whole tree in the root pom's `validate` phase, so every ordinary reactor `mvn verify` and every merge request pipeline enforces it. It scans `src/main/java` of every top-level `kekrop-*` module that is not exempt, blanking comments and string and char literals first, so a Javadoc or a message text never trips it. It fails the build on `System.out` or `System.err`, `System.getLogger` or `System.Logger`, `java.util.logging`, and a direct use of SLF4J, Log4j or Log4j2, commons-logging or JBoss logging. A failure message names each violation as file, line, code and rule.

### FRAMEWORK-LOGGING-4 — The check exempts kekrop-logger, the build-time modules and the fixtures by module name, so a new module is scanned until exempted
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-2, LOGGER-STRUCTURE-2, LOGGER-STRUCTURE-3

The exempt modules are `kekrop-logger` (the facade, the one place that reaches a backend), the build-time modules `kekrop-model`, `kekrop-bytecode`, `kekrop-engine`, `kekrop-maven-plugin` and every `*-handler` module, and the fixtures `kekrop-sample` and `kekrop-broken-sample`. Exemption is by name, not by a list of runtime modules, so a new module is scanned from its first commit and a new build-time module fails the build until it is added to the exempt names. Test sources, integration sandboxes and `target` are never scanned.

### FRAMEWORK-LOGGING-5 — The exempt uses are the JDBC getParentLogger signatures of ConnectionPool and RetryingDataSource, each exempted by file and exact line
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-2

`ConnectionPool` (`kekrop-database-core`) and `RetryingDataSource` (`kekrop-database-testkit`) return `java.util.logging.Logger` from `getParentLogger` because the JDBC `DataSource` interface mandates that signature; each method only throws `SQLFeatureNotSupportedException`. The check exempts exactly that one line in each of those two files, matched by file path and whitespace-collapsed code, so any other `java.util.logging` use in the same files still fails the build.

### FRAMEWORK-LOGGING-6 — The check proves itself on every build with a self-test that fails on a forbidden call and passes on a clean tree
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-2, FRAMEWORK-LOGGING-4, FRAMEWORK-LOGGING-5

The same program run with `--self-test`, in its own `validate` execution before the real scan, builds a throwaway tree and checks both outcomes: a clean runtime module with forbidden names only in comments, Javadoc and strings passes; a forbidden call is reported with its file and line; each forbidden family is caught; test sources and exempt modules are not scanned; the exempt `getParentLogger` signatures pass while another `java.util.logging` use in those files is reported.

### FRAMEWORK-LOGGING-3 — A runtime module that logs depends on kekrop-logger and never reaches a logging framework itself
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1, LOGGER-STRUCTURE-2, FRAMEWORK-MODULES-3, LIFECYCLE-STRUCTURE-1

A runtime module that logs reaches `kekrop-logger` and, through it, `kekrop-api`, either by declaring it or through `kekrop-lifecycle` (LIFECYCLE-STRUCTURE-1); it has no other logging dependency. The logging backend (SLF4J, Log4j2 or `java.util.logging`) is chosen by the application and reached only by the facade's reflection (LOGGER-STRUCTURE-2).
