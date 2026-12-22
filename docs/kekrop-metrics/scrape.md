### METRICS-SCRAPE-1 — A counter is exposed as name_total and a timer as name_seconds_count, with dots rewritten to underscores
- **kind:** req
- **depends:** METRICS-API-2, METRICS-API-4

`scrape()` returns the Prometheus text. A counter named `a.b` with tag `k=v` appears as `a_b_total{k="v"} <value>`; a timer named `a.b` appears with its occurrence count as `a_b_seconds_count{k="v"} <count>`. The tag keys and values are rendered as labels. The `_total` and `_seconds` suffixes and the dots-to-underscores rewrite are produced by the `PrometheusMeterRegistry`, never by `KekropMetrics`.

### METRICS-SCRAPE-2 — The scrape always carries the JVM memory, thread, class-loading and process uptime metrics
- **kind:** req
- **depends:** METRICS-API-1

`scrape()` contains `jvm_memory_used_bytes`, `jvm_threads_live_threads`, `jvm_classes_loaded_classes` and `process_uptime_seconds` whatever the caller has registered.

### METRICS-SCRAPE-3 — contentType() returns the fixed Prometheus text literal
- **kind:** req

`KekropMetrics.contentType()` returns exactly `text/plain; version=0.0.4; charset=utf-8`.

### METRICS-SCRAPE-4 — The content type is a literal so a client-library upgrade cannot change what the framework promises
- **kind:** info
- **depends:** METRICS-SCRAPE-3

The literal is independent of whatever the underlying Prometheus client library defaults to internally for its own `scrape()` output: a deliberate decoupling, so a future Micrometer or Prometheus-client upgrade cannot silently change the content type the framework serves.

### METRICS-SCRAPE-5 — A timer is also exposed as name_seconds_sum with the same labels
- **kind:** req
- **depends:** METRICS-SCRAPE-1

A timer named `a.b` with tag `k=v` also appears as `a_b_seconds_sum{k="v"} <total seconds>`, next to its `a_b_seconds_count` series.

### METRICS-SCRAPE-7 — The built-in binder set is fixed at class initialization with no opt-out, and naming is never done by KekropMetrics
- **kind:** info
- **depends:** METRICS-SCRAPE-2

Class initialization binds Micrometer's standard class-loader, memory, garbage-collection, thread, processor and uptime metrics to the registry exactly once; there is no switch to turn any of them off. `KekropMetrics` never renames or reshapes a metric name itself: the metric name a caller passes is the dot-notation name Micrometer receives (for example `http.server.requests`).

### METRICS-SCRAPE-6 — scrape() and contentType() are the accessors the monitor serves on GET /metrics
- **kind:** info
- **depends:** METRICS-SCRAPE-1, METRICS-SCRAPE-3, MONITOR-METRICS-1

`kekrop-monitor` calls these two to serve `GET /metrics` (MONITOR-METRICS-1). An application normally never calls `scrape()` itself unless it builds its own exposition endpoint.
