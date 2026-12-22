### MONITOR-MODULE-1 — KekropMonitorModule has the id kekrop-monitor and declares itself run-first
- **kind:** req
- **depends:** LIFECYCLE-MODULE-7, LIFECYCLE-ORDERING-8

`new KekropMonitorModule().id()` returns `KekropMonitorModule.ID`, which is `kekrop-monitor`, and `first()` returns true. The ordering that `first()` buys (this module's `init()` before every other module's) is the contract of `KekropModule#first()` in `kekrop-lifecycle`.

### MONITOR-MODULE-2 — init() opens the port at once, so /health/live answers while another module's init() is still running
- **kind:** req
- **depends:** MONITOR-MODULE-1

With `monitor.enabled` true, `init(registry)` binds and starts the server before returning; it is never deferred to `started()`. In a lifecycle holding the monitor and a module blocked inside its own `init()`, `GET /health/live` answers 200 while that `init()` is still running.

### MONITOR-MODULE-3 — boundPort() is empty before init() and then reports the port actually bound, ephemeral ports included
- **kind:** req
- **depends:** MONITOR-MODULE-2, MONITOR-CONFIG-2

`boundPort()` returns `OptionalInt.empty()` on a module that has not run `init()`. After `init()` with `monitor.port=0` it returns the port the OS actually assigned, and the server answers on it.

### MONITOR-MODULE-4 — With monitor.enabled=false init() opens no port, ignores KekropRunningModules, and shutdown() is a no-op
- **kind:** req
- **depends:** MONITOR-MODULE-1

`init()` returns before reading the `KekropRunningModules` entry from the registry (a registry without it does not fail), `boundPort()` stays empty for the whole run, and `shutdown()` does not throw.

### MONITOR-MODULE-5 — A KekropMonitorConfig in the registry wins, otherwise the loader's environment, file and default chain applies
- **kind:** req
- **depends:** MONITOR-CONFIG-5

The module uses the `KekropMonitorConfig` entry of the registry when one is present; with no entry it uses what `KekropMonitorConfigLoader.load` yields, which is exactly `KekropMonitorConfig.defaults()` for an empty environment and no properties resource.

### MONITOR-MODULE-6 — shutdown() after init() closes the service port
- **kind:** req
- **depends:** MONITOR-MODULE-2, MONITOR-SERVER-5

After `init()` opened the port, `shutdown()` stops the server this module opened: a connection attempt to the formerly bound port is refused.

### MONITOR-MODULE-10 — Shutdown order is the lifecycle's contract, not this class's
- **kind:** info
- **depends:** MONITOR-MODULE-6, MONITOR-SERVER-6

That a run-first module shuts down last is the contract of `KekropModule#first()`; this class does not implement the ordering and only stops the server it opened (MONITOR-SERVER-6).

### MONITOR-MODULE-7 — The module is a ServiceLoader participant and never runs unless the lifecycle is started
- **kind:** info

`META-INF/services/org.kekrop.lifecycle.KekropModule` lists `org.kekrop.monitor.KekropMonitorModule`, exactly as `kekrop-web-core` and `kekrop-database-core` register theirs. An application that never calls `KekropLifecycle#start` never runs this module at all.

### MONITOR-MODULE-8 — init() rather than started() opens the port because the port must answer /health/live from the very start of startup
- **kind:** info

`KekropWebModule` prepares in `init` and opens in `started` so the web server never accepts traffic before another module's startup has finished. `kekrop-monitor` needs the opposite guarantee: the port answers `/health/live` while some other module's `init()` is still running, for example a slow backfill, which an orchestrator uses to tell a live but still starting process from a dead one. Deferring to `started()` would defeat the module's purpose.

### MONITOR-MODULE-9 — An enabled init() without the KekropRunningModules registry entry throws the lifecycle's missing-entry exception and opens no port
- **kind:** req
- **depends:** MONITOR-MODULE-4, LIFECYCLE-REGISTRY-4, LIFECYCLE-EXCEPTION-2

When `monitor.enabled` is true, `init()` calls `registry.get(KekropRunningModules.class, ID)`; a registry without that entry makes `KekropMissingRegistryEntryException` propagate, and `boundPort()` stays empty.

### MONITOR-MODULE-11 — The running-modules entry is layered on by the lifecycle, and a bind failure surfaces from init()
- **kind:** info
- **depends:** MONITOR-MODULE-9, MONITOR-SERVER-4

`KekropLifecycle` layers the `KekropRunningModules` entry onto every module's registry, so an application started through it never hits MONITOR-MODULE-9. A port that cannot be bound throws `KekropMonitorException` out of `init()` (MONITOR-SERVER-4).
