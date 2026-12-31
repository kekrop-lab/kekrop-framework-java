### WEB-CORE-METRICS-1 — Every metric goes through the kekrop-metrics API and no Micrometer type appears in the module
- **kind:** info
- **depends:** METRICS-ISOLATION-4

A structural rule, not a stylistic one: the reason `kekrop-metrics` is its own module is that the engine can be swapped without touching a consumer, which only holds if a consumer never imports the engine's own types.

### WEB-CORE-METRICS-2 — Every request is timed once as http.server.requests tagged with method, route template and status class, unconditionally
- **kind:** req
- **depends:** WEB-CORE-METRICS-10

`http.server.requests` is a timer tagged `method` (WEB-CORE-METRICS-10), `route` and `status` (the response status class, `2xx` to `5xx`, `status / 100` followed by `xx`, never the exact code). It is recorded exactly once per request, including every error response, from the response callback's `succeeded()` or `failed()` (whichever the `Callback` contract calls), the same single completion point the access log uses, but never gated by `accessLogEnabled`: metrics are always on. `route` is the matched route's registered template (`RouteMatch.Handled#routeTemplate()`, the automatic `HEAD` entry carrying its `GET` route's template), never the concrete path.

### WEB-CORE-METRICS-3 — Every response that reached no handler is tagged UNMATCHED
- **kind:** req
- **depends:** WEB-CORE-METRICS-2

The fixed constant `UNMATCHED` covers a `404` with no route and also every other no-route answer (`OptionsHandled`, `MethodNotAllowed`, a CORS preflight answered before routing, an unrecognized verb): none reaches a consumer's handler either, so treating them identically keeps the tag's cardinality bounded (never raw paths or ids) instead of inventing a third tag value.

### WEB-CORE-METRICS-4 — http.server.requests.active counts requests in flight from the top of handle until each is counted out exactly once
- **kind:** req

A single JVM-wide `AtomicInteger` incremented at the very top of `RequestDispatchHandler#handle`, so "in flight" covers the whole request including the asynchronous part of the response write (Jetty's `Response#write` returns before the write completes). Every counted request is counted out exactly once: when its response completes or fails (the response callback and the request's own completion listener, whichever fires first), or, when `KekropWeb#stop()` aborts it while its handler is still running, when the handler returns. It returns to `0` once every request has been counted out.

### WEB-CORE-METRICS-5 — http.server.requests.rejected counts body-limit rejections tagged upload-size or body-size
- **kind:** req
- **depends:** WEB-CORE-DISPATCH-9

Tagged `reason`: `upload-size` for a multipart request (`MultipartParser`'s per-file or per-request limits) and `body-size` for any other request (the non-multipart cap, declared or chunked, including a per-route `@MaxBodySize` override). Both causes throw the same `KekropPayloadTooLargeException`, caught by the one catch clause. The reason is derived from the same multipart media-type check the body cap uses: a multipart body is passed through unchanged, so a `KekropPayloadTooLargeException` escaping a multipart request can only be the parser's, and one escaping any other request only the cap, so re-deriving it at the catch site is exact, not a heuristic. The counter is incremented in addition to the timer, which records the same `413` under its own tags.

### WEB-CORE-METRICS-6 — The WebSocket metrics are ws.connections.active, ws.messages.in and ws.messages.out, all untagged
- **kind:** req
- **depends:** WEB-CORE-SOCKET-21, WEB-CORE-SOCKET-23

`ws.connections.active` is a gauge over a JVM-wide `AtomicInteger` that `SocketConnectionRegistry#add` and `#remove` adjust only when the underlying set operation actually changed membership, never on the already-present or already-absent no-op paths, so the count never drifts from the number of connections in the registry, which a connection leaves at a server close (WEB-CORE-SOCKET-23). `ws.messages.in` is incremented for every received text frame and `ws.messages.out` for every send except one after a server close (WEB-CORE-SOCKET-21), in `onWebSocketText` and `sendText`, as a plain uncached `KekropMetrics.counter(name).increment()` at each site (a counter's identity contract makes a repeated lookup as correct as a cached one, the idiom `ConnectionPool` uses in `kekrop-database-core`). There is no per-address or per-connection breakdown, so no tag.

### WEB-CORE-METRICS-7 — prepare registers five Jetty gauges under fixed names
- **kind:** req

`KekropWeb#prepare` registers the gauges `jetty.threads.size`, `jetty.threads.busy`, `jetty.threads.idle`, `jetty.threads.queue` and `jetty.connections.active`, so each name is present in the `KekropMetrics` scrape once a server has been prepared.

### WEB-CORE-METRICS-11 — The Jetty gauges read this instance's thread pool and connection statistics, and the first registered supplier keeps winning
- **kind:** info
- **depends:** WEB-CORE-METRICS-7, WEB-CORE-METRICS-9, METRICS-API-8

The four thread gauges read `QueuedThreadPool#getThreads`, `#getBusyThreads`, `#getIdleThreads` and `#getQueueSize`; `jetty.connections.active` reads a `ConnectionStatistics` bean (a Jetty `Connection.Listener`, so this module never counts connections by hand) installed on the connector. Known limitation: a genuinely new pair of objects exists after every restart, so the "first supplier wins" contract of `KekropMetrics#gauge` applies unavoidably: after a second `KekropWeb` starts in the same JVM these five keep reading the first server's, possibly already stopped, pool and connection count. Production runs one `kekrop-web` runtime per JVM, and `KekropWeb` carries no consumer-facing instance name to tag the gauges with.

### WEB-CORE-METRICS-9 — The in-flight and connection gauges are JVM-wide counters registered once because a per-instance supplier would be pinned to the first runtime
- **kind:** info
- **depends:** METRICS-API-8

`KekropMetrics#gauge` keeps the first supplier for a name and tag identity, and `RequestDispatchHandler` and `SocketConnectionRegistry` are re-created on every `prepare` call, so registering per instance would pin the gauge to whichever `KekropWeb` started first in the JVM (a real risk for an object recreated on every restart). A JVM-wide counter registered once, in a static initializer, sidesteps the trap since nothing about it changes across a restart.

### WEB-CORE-METRICS-10 — The method tag of http.server.requests is the method name when it is one of the seven HttpVerb constants and `_OTHER` otherwise
- **kind:** req
- **depends:** METRICS-TAGS-3, WEB-CORE-DISPATCH-1

The route tag uses the registered template and the status tag the class, so cardinality stays small (the caller's responsibility for tag hygiene is METRICS-TAGS-3). The `method` tag is the method name when it is one of the seven `HttpVerb` constants (GET, POST, PUT, PATCH, DELETE, OPTIONS, HEAD), compared exactly as `parseVerb` does, and `_OTHER` otherwise (the OpenTelemetry value for a method unknown to the instrumentation). A request with an unrecognized method token therefore adds no tag value: it is answered `404` (WEB-CORE-DISPATCH-1) and recorded under route `UNMATCHED` with `method=_OTHER`. The access log keeps the method as received; no other tag changes.
