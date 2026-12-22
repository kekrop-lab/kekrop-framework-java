### MONITOR-SERVER-1 — The service port is separate and infrastructure-only, never the public API port
- **kind:** info

The monitor serves `GET /health/live`, `GET /health/ready` and `GET /metrics` on its own HTTP port, never the port `kekrop-web` opens. Health and metrics are for infrastructure and must not be reachable through the public reverse proxy the way the web port is.

### MONITOR-SERVER-2 — The server is the JDK's com.sun.net.httpserver with no Jetty and no dependency on kekrop-web
- **kind:** info
- **depends:** FRAMEWORK-MODULES-5

`KekropMonitorServer` is a thin wrapper over `com.sun.net.httpserver.HttpServer`. The module's dependencies are `kekrop-lifecycle` and `kekrop-metrics`, apart from the build-time annotations and test libraries. Both the HTTP exchanges and the readiness checks run on separate virtual-thread-per-task executors that the server owns.

### MONITOR-SERVER-3 — The three paths are public constants and never configuration keys
- **kind:** info
- **depends:** MONITOR-DESCRIPTOR-1

`KekropMonitorServer.PATH_LIVE` is `/health/live`, `PATH_READY` is `/health/ready` and `PATH_METRICS` is `/metrics`. No configuration key moves them (MONITOR-DESCRIPTOR-1 lists the only keys).

### MONITOR-SERVER-4 — open() on a port that cannot be bound throws KekropMonitorException naming the port, and port() reports the bound port
- **kind:** req
- **depends:** MONITOR-MODULE-2

`KekropMonitorServer.open(config, runningModules)` binds and starts at once. When the port is already in use it throws `KekropMonitorException` with the message "Failed to open the kekrop-monitor service port <port>." and the `IOException` as its cause. It does not read `config.enabled()` (that is the caller's concern): called with `enabled` false it still opens a port. `port()` returns the real bound port, resolving a requested `0`.

### MONITOR-SERVER-5 — After stop() the service port no longer accepts connections
- **kind:** req
- **depends:** MONITOR-SERVER-4

`stop()` ends the server at once: a connection attempt to the formerly bound port is refused.

### MONITOR-SERVER-6 — Open and stop manage two executors and give no grace period
- **kind:** info
- **depends:** MONITOR-SERVER-4, MONITOR-SERVER-5, MONITOR-ROUTING-4

`open` registers one root handler (MONITOR-ROUTING-4); on a binding failure it closes both executors before throwing. `stop()` calls `HttpServer.stop(0)`, so an in-flight exchange may finish but there is no further grace period, then closes the readiness-check executor and the HTTP executor.
