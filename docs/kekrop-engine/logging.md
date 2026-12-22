### ENGINE-LOGGING-1 — EngineLog is a minimal info and warn sink with no logging facade
- **kind:** info
- **depends:** ENGINE-LOGGING-6

`EngineLog` has no external dependency and no SLF4J: the build-time log must not drag a logging facade into the engine. It offers an info and a warn sink and no typed or structured channel. The info sink carries the per-handler elapsed-timing lines and the run summary (ENGINE-LOGGING-6).

### ENGINE-LOGGING-2 — The console log writes info to stdout and warn to stderr
- **kind:** req
- **depends:** ENGINE-LOGGING-1

The default console log is one shared stateless instance that writes `info` messages to standard output and `warn` messages to standard error.

### ENGINE-LOGGING-3 — Context.log hands a handler the log the engine itself logs through
- **kind:** info

`Context.log()` lets a handler surface a non-fatal, build-should-know condition, such as an unresolved hierarchy walk, without failing the build. `ClassWorld` overrides the default with the run's injected `EngineLog` (the console log when none is injected), and `KekropEngine.run` passes its own `log`, the same log it uses for the per-run summary.

### ENGINE-LOGGING-4 — Context.log defaults to the console log for an implementor that does not override it
- **kind:** req
- **depends:** ENGINE-LOGGING-3

The `default` method returns `EngineLog.console()`, so every existing `Context` implementor, test fixtures included, compiles unchanged and inherits the console log. A `ClassWorld` built without a log logs to the console.

### ENGINE-LOGGING-5 — A handler's log call reaches the log injected into the engine
- **kind:** req
- **depends:** ENGINE-LOGGING-3

A WARN a handler writes through `Context.log()` during `KekropEngine.run` lands in the `EngineLog` given to `KekropEngine(EngineLog)`, and a `ClassWorld` built with a log returns exactly that instance from `log()`.

### ENGINE-LOGGING-6 — The run emits per-handler timing lines and a changed-class summary
- **kind:** info
- **depends:** ENGINE-LOGGING-1

After the pass, in chain order, the engine logs one `handler <class>: N class(es) in M ms` line for each handler that ran at least once (handlers that never matched a class are skipped; the loop is class-major, so timings are summed slice by slice and reported in whole milliseconds), then `pass complete: X of Y class(es) changed`.

### ENGINE-LOGGING-7 — The stitched-neighbor line is logged only when a neighbor was loaded
- **kind:** req
- **depends:** ENGINE-NEIGHBOR-19

A run that loads at least one neighbor on demand logs `stitched N neighbor(s)` beside the `pass complete` line, additively. A run that loads no neighbor emits no such line at all, so the common no-neighbor path stays quiet.
