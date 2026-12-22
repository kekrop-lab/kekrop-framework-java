### MONITOR-ROUTING-1 — Any other path answers 404, and a path must match exactly
- **kind:** req

`GET /nope` answers 404, and so does `GET /health/live/extra`: a known path followed by more segments is not the known path.

### MONITOR-ROUTING-2 — A POST to /health/live, /health/ready or /metrics answers 405
- **kind:** req

A `POST` on each of the three known paths answers 405.

### MONITOR-ROUTING-3 — Every method other than GET answers 405 on a known path, a query string never changes the match, and 404 and 405 carry no body
- **kind:** req
- **depends:** MONITOR-ROUTING-1, MONITOR-ROUTING-2

On each of `/health/live`, `/health/ready` and `/metrics` the method is compared with `GET` ignoring case: every other method, `HEAD` included, answers 405. The match uses the request path without its query string, so `GET /health/live?x=1` answers 200. Both 404 and 405 are sent with an empty body and no `Content-Type` header.

### MONITOR-ROUTING-4 — The server resolves 404 and 405 itself through one root handler
- **kind:** info
- **depends:** MONITOR-ROUTING-3

`KekropMonitorServer` registers a single `"/"` context and matches the path against the three constants, so the behaviour never depends on `HttpServer`'s unspecified fallback for an unmatched context.
