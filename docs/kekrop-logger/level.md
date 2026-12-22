### LOGGER-LEVEL-1 — LogLevel declares seven levels from most verbose to most severe
- **kind:** req
- **depends:** LOGGER-ANNOTATION-3

The constants are `FINEST`, `FINER`, `FINE`, `CONFIG`, `INFO`, `WARNING`, `SEVERE`, in that declaration order. The names follow the `java.util.logging.Level` scale, and the level is defined here rather than against any logging library.

### LOGGER-LEVEL-2 — Each level maps one to one to the matching JUL level
- **kind:** req
- **depends:** LOGGER-LEVEL-1

`SEVERE`, `WARNING`, `CONFIG`, `FINE`, `FINER`, `FINEST` and `INFO` map to the JUL `Level` constant of the same name.

### LOGGER-LEVEL-3 — SLF4J and Log4j2 receive the level as a coarser method name
- **kind:** req
- **depends:** LOGGER-LEVEL-1

`SEVERE` maps to `error`, `WARNING` to `warn`, `FINE` to `debug`, `FINER` and `FINEST` to `trace`, `INFO` and `CONFIG` to `info`. One mapping serves both frameworks because they expose the same method names.

### LOGGER-LEVEL-4 — The SLF4J and Log4j2 mapping is coarser than the enumeration
- **kind:** info
- **depends:** LOGGER-LEVEL-3

`FINER` and `FINEST` both become `trace`, and `CONFIG` has no dedicated method and is logged as `info`; only the JUL fallback keeps all seven levels distinct.
