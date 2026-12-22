### MONITOR-METRICS-1 — GET /metrics answers 200 with the KekropMetrics scrape text under KekropMetrics.contentType()
- **kind:** req
- **depends:** METRICS-SCRAPE-1, METRICS-SCRAPE-3, MONITOR-ROUTING-2

The body is the text `KekropMetrics.scrape()` returns (a counter registered before the request appears in it under its Prometheus name) and the `Content-Type` header equals `KekropMetrics.contentType()`. Serving `/metrics` does not disturb `/health/live`, which keeps answering 200 with `{"status":"UP"}`. A method other than GET answers 405 (MONITOR-ROUTING-2).

### MONITOR-METRICS-2 — The scrape is produced fresh on every request
- **kind:** req
- **depends:** MONITOR-METRICS-1

`KekropMonitorServer` caches nothing of its own: a counter incremented between two `GET /metrics` requests shows its new value in the second answer.

### MONITOR-METRICS-4 — A scrape failure answers 500 with an empty body without touching /health
- **kind:** info
- **depends:** MONITOR-METRICS-1

A `Throwable` from `KekropMetrics.scrape()` (defensive only, since `scrape()` is not documented to throw) answers 500 with an empty body, caught entirely inside the `/metrics` handler so that it can never take `/health/live` or `/health/ready` down with it.

### MONITOR-METRICS-3 — The module depends on kekrop-metrics only for this endpoint, and the metrics path is a fixed constant
- **kind:** info
- **depends:** METRICS-CONFIG-1, MONITOR-SERVER-3

`/metrics` is `KekropMonitorServer.PATH_METRICS`; neither `kekrop-metrics` nor this module defines a configuration key for it (METRICS-CONFIG-1, MONITOR-SERVER-3). The module depends on `kekrop-metrics` for this endpoint only.
