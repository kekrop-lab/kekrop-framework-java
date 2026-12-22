### MONITOR-HEALTH-1 — GET /health/live answers 200 with {"status":"UP"} whenever the process can answer at all
- **kind:** req

The response body is exactly `{"status":"UP"}`. The endpoint runs no dependency check and consults no module.

### MONITOR-HEALTH-2 — GET /health/ready answers 200 when every running module is ready and 503 otherwise, with a status and per-module checks body
- **kind:** req
- **depends:** MONITOR-READINESS-1

The body is `{"status":"UP"|"DOWN","checks":{"<module id>":"UP"|"DOWN",...}}`. While some module's `ready()` is false the answer is 503 with `"status":"DOWN"` and that module `DOWN`; once every module reports ready the next request answers 200 with `"status":"UP"` and every module `UP`.

### MONITOR-HEALTH-3 — The readiness body carries module ids and UP or DOWN only, never a reason, message, version, host or stack trace
- **kind:** req
- **depends:** MONITOR-HEALTH-2

A readiness body matches the shape of MONITOR-HEALTH-2 and contains none of the words reason, message, version, host, exception or stack. A module's failure detail stays inside the process.

### MONITOR-HEALTH-4 — Health bodies are written by hand as JSON text because the module carries no JSON library
- **kind:** info
- **depends:** MONITOR-HEALTH-6

The module has no JSON library dependency, so the health bodies are written as JSON text by hand. The writer is deliberately narrow because the only strings embedded are module ids, never input off the wire. The observable result is MONITOR-HEALTH-6.

### MONITOR-HEALTH-5 — With no running module the readiness answer is 200 with an empty checks object, and checks keep the running-modules order
- **kind:** req
- **depends:** MONITOR-HEALTH-2, LIFECYCLE-RUNNING-2

The status is the conjunction of the per-module results, so an empty `KekropRunningModules` yields 200 and `{"status":"UP","checks":{}}`. The entries of `checks` keep the order in which the running-modules view lists the modules.

### MONITOR-HEALTH-6 — Health bodies are UTF-8 JSON with the JSON content type and an escaped module id
- **kind:** req
- **depends:** MONITOR-HEALTH-2, MONITOR-HEALTH-4, MONITOR-METRICS-1, MONITOR-ROUTING-3

The bodies of `/health/live` and `/health/ready` carry `Content-Type: application/json; charset=utf-8` and are encoded as UTF-8; the `/metrics` body carries `KekropMetrics.contentType()` instead (MONITOR-METRICS-1). A module id is escaped in the `checks` object: the double quote and the backslash by a backslash, `\n`, `\r` and `\t` as those escapes, any other character below U+0020 as `\u00XX`. The 404 and 405 answers have no body and no `Content-Type` (MONITOR-ROUTING-3).
