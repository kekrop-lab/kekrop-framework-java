### WEB-CORE-SERVER-1 — The HTTP and WebSocket server is Jetty 12 and the system offers no swappable server backend
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-8

The server is Jetty 12, with WebSocket support as a requirement, and there is no backend SPI for the HTTP server (FRAMEWORK-PAIRS-8).

### WEB-CORE-SERVER-3 — KekropWeb starts the server through start, or through the separable prepare and open, and stops it through stop or close
- **kind:** req

`KekropWeb.start(config)` returns the running instance (`AutoCloseable`, same idiom as `KekropDatabase.open(config)` and `close()`) and is `prepare` followed by `open`. `prepare(config)` discovers the route and socket registrars with `ServiceLoader` over the context class loader and builds the not-yet-listening server (no port is bound); `open()` binds the port, starts accepting connections and logs `kekrop-web listening on port <port>.`; `port()` returns the bound local port (so `0` in the config yields the chosen ephemeral port); `stop()` stops the server and `close()` is `stop()`. Both `prepare` and `open` are public on `KekropWeb` itself.

### WEB-CORE-SERVER-4 — A failed open or stop is a KekropWebCoreException and a bind failure names the port and the likely collisions
- **kind:** req

`open()` detects a `BindException` anywhere in the failure's cause chain and throws `KekropWebCoreException` whose message names the configured port and the two likely collision shapes (a manual `KekropWeb.start`/`open` call running together with the lifecycle loader's `KekropWebModule` for the same port, or an unrelated process already listening on it); every other startup failure keeps the generic message `kekrop-web failed to start.`. A failing `stop()` throws `KekropWebCoreException` (`kekrop-web failed to stop cleanly.`).

### WEB-CORE-SERVER-5 — KekropWeb.address returns a handle on the most recently prepared runtime and fails fast before any exists
- **kind:** req
- **depends:** WEB-CORE-ROUTE-13

The static `address(String)` canonicalizes the address (WEB-CORE-ROUTE-13) and returns a `KekropSocketAddress` bound to the runtime registered by the latest `prepare`/`start`; with no such runtime it throws `KekropWebCoreException` (the fail-fast idiom of `KekropDatabase`'s static access), never a `NullPointerException`. It is the one static exception to the instance idiom. Stopping an instance already superseded by a newer `prepare` never clobbers the newer registration.

### WEB-CORE-SERVER-6 — The port must not open before the rest of the application has come up, which is why prepare and open are split
- **kind:** info
- **depends:** LIFECYCLE-STARTUP-6, LIFECYCLE-MODULE-3

`prepare` can be called from a module's `init()` and `open` from its `started()` whichever package that module lives in, so the port opens only after every module's `init()` has succeeded (LIFECYCLE-STARTUP-6).

### WEB-CORE-SERVER-7 — address resolves against the most recently prepared runtime, and stop clears that anchor only after the server has stopped
- **kind:** info
- **depends:** WEB-CORE-SERVER-5

`KekropWebConfig` carries no `name()`, so there is nothing to disambiguate a named lookup by; one `AtomicReference` set at the end of `prepare` is the whole mechanism, and `address(String)` returns a thin, immediate handle that never snapshots the connection set when obtained but only when `send` runs. `stop()` clears the anchor in a `finally` block after `server.stop()` returns: `Server#stop()` does not return until every thread it owns has finished its request, so no in-flight call to `address(String)` can still be resolving against this instance.

### WEB-CORE-SERVER-8 — Jetty's thread pool, idle timeout, header size and connection limit come from the configuration, and only a positive connection limit installs one
- **kind:** req

`prepare` builds `QueuedThreadPool(maxThreads, minThreads)`, a connector idle timeout of `idleTimeoutSeconds * 1000` milliseconds, a request header size of `maxHeaderSizeBytes`, and adds a `NetworkConnectionLimit` bean only when `maxConnections > 0`: `0`, the default, means Jetty's own unlimited behaviour, so installing nothing is the correct reading, never a limit of literal zero. All are local variables in `prepare`, never new fields.

### WEB-CORE-SERVER-9 — A header block over the configured size gets Jetty's own 431 before routing, with no ProblemDetails body and no code
- **kind:** req
- **depends:** WEB-CORE-SERVER-8

The answer is produced by Jetty before this framework's routing runs. A server started with non-default thread-pool, idle-timeout or connection-limit values still starts and serves an ordinary request.

### WEB-CORE-SERVER-10 — HTTP requests and WebSocket upgrades share one server and one port
- **kind:** info
- **depends:** WEB-CORE-SOCKET-2, WEB-CORE-DISPATCH-1, WEB-CORE-DISPATCH-6, WEB-CORE-MULTIPART-10

`prepare` wires a Jetty WebSocket upgrade handler that maps every path (`/*`) to the `SocketDispatchHandler` (the socket half, WEB-CORE-SOCKET-2) in front of the `RequestDispatchHandler` that serves ordinary HTTP (WEB-CORE-DISPATCH-1 to WEB-CORE-DISPATCH-6), both built from the same configuration, trusted-proxy resolver and CORS policy. `RequestDispatchHandler` declares blocking invocation (WEB-CORE-MULTIPART-10).

### WEB-CORE-SERVER-11 — Stopping the server is immediate: an in-flight response is aborted and open sockets end without a close handshake
- **kind:** req
- **depends:** WEB-CORE-SERVER-3, WEB-CORE-SERVER-7

`stop()` configures neither a graceful shutdown nor a stop timeout, so it does not wait for in-flight requests to complete. A response still being written when `stop()` runs is aborted (the client sees a closed connection), and every open WebSocket connection is dropped without a close handshake (the client sees an abnormal closure, status `1006`). `stop()` returns once the Jetty server has stopped.

### WEB-CORE-SERVER-12 — The request line and the whole header block must arrive within 20 seconds of the server starting to read the request, or the connection is closed
- **kind:** req
- **depends:** WEB-CORE-SERVER-8, WEB-CORE-SERVER-9

The deadline is 20 seconds and covers the request line and the complete header block. It starts at the request's first byte; for a request pipelined behind an earlier one on the same connection it starts when the server begins reading that request after the earlier response, not when its bytes arrived. A connection whose head is still incomplete when it expires is closed with a plain close: no `408 Request Timeout` is sent first (an incomplete head is not yet a request). The value is fixed: there is no configuration key, so `KekropWebConfig` does not expose it. A head completed within the deadline is served as usual, however slowly it was sent, and a header block over the configured size still gets the `431` of WEB-CORE-SERVER-9. An idle keep-alive connection waiting for its next request is governed by the connector idle timeout (WEB-CORE-SERVER-8) alone.

### WEB-CORE-SERVER-13 — The head deadline exists because the idle timeout restarts on every read and so cannot bound a trickled head
- **kind:** info
- **depends:** WEB-CORE-SERVER-12, WEB-CORE-SERVER-8

A client sending the head one byte just inside each idle-timeout window would hold a connection for about the maximum header size times the idle timeout (the slowloris shape). A total deadline on the head bounds it; Apache httpd `mod_reqtimeout` and nginx `client_header_timeout` follow the same practice, including the start of the clock for a pipelined request when the server begins reading it (WEB-CORE-SERVER-12).
