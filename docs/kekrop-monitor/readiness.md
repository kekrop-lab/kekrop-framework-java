### MONITOR-READINESS-1 — Readiness polls the same running module instances the lifecycle holds, never a fresh ServiceLoader rediscovery
- **kind:** info
- **depends:** MONITOR-CONFIG-1, LIFECYCLE-RUNNING-1, LIFECYCLE-RUNNING-3, LIFECYCLE-MODULE-6

`KekropMonitorModule#init` reads the `KekropRunningModules` entry that `KekropLifecycle` layers onto every module's registry. At request time `KekropMonitorServer` reads its current entries and calls `KekropModule#ready()` on those same instances, all in parallel, each bounded by `checkTimeoutSeconds` (MONITOR-CONFIG-1).

### MONITOR-READINESS-2 — A module whose ready() has not returned within the check timeout is DOWN for that probe and its check is never started a second time
- **kind:** req
- **depends:** MONITOR-HEALTH-2

With a module whose `ready()` blocks, the first `GET /health/ready` answers 503 with that module `DOWN` and `ready()` has been called once. A second request, still while the call is blocked, answers 503 with the module `DOWN` and `ready()` has still been called exactly once: the probe reuses the in-flight check, so a hung module cannot pile up threads.

### MONITOR-READINESS-3 — A module whose ready() throws is DOWN
- **kind:** req
- **depends:** MONITOR-HEALTH-2

When a module's `ready()` throws, `GET /health/ready` answers 503 with that module `DOWN`, and the endpoint itself still answers.

### MONITOR-READINESS-4 — Once a check has completed the next probe calls ready() again and never reuses the finished result
- **kind:** req
- **depends:** MONITOR-READINESS-2

Probes run one after another: a module that answered not ready to the first probe and ready to the second is `UP` in the second answer. Only a check that has not yet returned is ever reused; a completed one is replaced by a fresh call.

### MONITOR-READINESS-5 — The in-flight map replaces a completed check atomically with the read
- **kind:** info
- **depends:** MONITOR-READINESS-4

A completed check is replaced in the same atomic step that reads the in-flight map, so a probe never reads a stale finished check, whether it returned a value, finished exceptionally or finished after an earlier probe had timed out on it. Entries are keyed by module id, so a probe never starts a second check for an id while one is running.

### MONITOR-READINESS-6 — Any Throwable from ready(), an Error included, counts as DOWN
- **kind:** req
- **depends:** MONITOR-READINESS-1, MONITOR-READINESS-3, LIFECYCLE-RUNNING-3, LIFECYCLE-MODULE-6

When `ready()` throws an `Error` (not merely a `RuntimeException`), `GET /health/ready` answers 503 with that module `DOWN` and the endpoint still answers. The `KekropModule#ready()` contract tells a caller to treat any thrown exception as not ready.

### MONITOR-READINESS-7 — The timeout bounds each wait separately, so n hanging modules delay one probe by about n times the timeout
- **kind:** req
- **depends:** MONITOR-READINESS-2

The probe starts every check first, then waits on them one after another, each wait up to the full `checkTimeoutSeconds`. With n modules whose `ready()` all hang, one `GET /health/ready` answers 503 with every one of them `DOWN` only after at least n times the timeout has passed.

### MONITOR-READINESS-8 — An interrupt while waiting restores the interrupt flag, and a timeout leaves the background check running
- **kind:** info
- **depends:** MONITOR-READINESS-6, MONITOR-READINESS-2

An `InterruptedException` while waiting on a check restores the thread's interrupt flag and reports that module DOWN. A timeout reports DOWN and deliberately leaves the check in the in-flight map (MONITOR-READINESS-2).
