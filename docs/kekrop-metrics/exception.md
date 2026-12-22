### METRICS-EXCEPTION-1 — KekropMetricsException is an unchecked RuntimeException built from a message
- **kind:** req
- **depends:** METRICS-TAGS-1

`KekropMetricsException` extends `RuntimeException`, and `new KekropMetricsException(message)` keeps that message as `getMessage()`.

### METRICS-EXCEPTION-2 — Checked exceptions are rejected across this surface, and only a malformed tag list or a bad counter amount throws
- **kind:** info
- **depends:** METRICS-EXCEPTION-1, METRICS-TAGS-1, METRICS-TAGS-2, METRICS-API-6, FRAMEWORK-EXCEPTIONS-1

Checked exceptions are deliberately rejected across this surface, the same `SQLException` lesson `KekropDatabaseException` names: one checked member in an otherwise unchecked API forces try/catch ceremony wherever a metric is merely recorded. `KekropMetrics` throws `KekropMetricsException` only for a tag list that does not shape key/value pairs (METRICS-TAGS-1, METRICS-TAGS-2); a counter increment that is negative or not finite throws `IllegalArgumentException` (METRICS-API-6). Exception naming across modules is deliberately non-uniform (FRAMEWORK-EXCEPTIONS-1).
