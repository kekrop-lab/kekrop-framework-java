### WEB-CORE-LIFECYCLE-1 — KekropWebModule is the module's ServiceLoader-registered visiting card with the id kekrop-web
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1

`KekropWebModule` implements `KekropModule`, has `ID` `kekrop-web`, and is listed in the module's `META-INF/services/org.kekrop.lifecycle.KekropModule`, so the lifecycle loader discovers it like `KekropDatabaseModule` (LIFECYCLE-MODULE-1).

### WEB-CORE-LIFECYCLE-2 — init prepares the server without binding the port, started opens it and stopping stops it
- **kind:** req
- **depends:** WEB-CORE-LIFECYCLE-4, WEB-CORE-LIFECYCLE-7, WEB-CORE-LIFECYCLE-8, LIFECYCLE-STARTUP-6

`init(registry)` resolves the config (WEB-CORE-LIFECYCLE-4) and calls `KekropWeb.prepare(config)`: routes are discovered and the Jetty server is built, no port opens. `started()` calls `KekropWeb.open()` once every module's `init()` has succeeded. `stopping()` stops the server (WEB-CORE-LIFECYCLE-7); `shutdown()` releases whatever `stopping()` did not (WEB-CORE-LIFECYCLE-8). `started()`, `stopping()` and `shutdown()` before `init()` are no-ops. The module never accepts a request before the rest of the application, including another feature's own startup such as a database connection, has come up (LIFECYCLE-STARTUP-6).

### WEB-CORE-LIFECYCLE-3 — ready() is one volatile flag that is true only while the port is actually open
- **kind:** req
- **depends:** LIFECYCLE-MODULE-6

`ready()` is `false` before `init()`, after `init()` and before `started()`, after a failed `started()` (the flag is set only once `open()` has returned without throwing), and from the instant `stopping()` begins, or `shutdown()` begins when `stopping()` did not run; it is `true` after a successful `started()`. The method that begins the stop sets it `false` before the server is actually stopped, mirroring `KekropDatabaseModule#shuttingDown`, so a concurrent poller never observes a stale "ready" mid-shutdown. There is no I/O to fail, so the method never throws (LIFECYCLE-MODULE-6).

### WEB-CORE-LIFECYCLE-4 — A KekropWebConfig in the module registry wins and otherwise the config is loaded from the shared source
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-7, WEB-CORE-CONFIG-2

Config resolution takes the registry entry first (`KekropModuleRegistry#tryGet(KekropWebConfig.class)`, LIFECYCLE-REGISTRY-7) and falls back to `KekropWebConfigLoader.load(classLoader)`. There is no third "neither source supplied a config" failure branch, unlike `KekropDatabaseModule`: a database URL has no sensible default but every web member has one (WEB-CORE-CONFIG-2), so the fallback always succeeds.

### WEB-CORE-LIFECYCLE-5 — The module declares no after() because the port opens in started() and never in init()
- **kind:** info
- **depends:** WEB-CORE-LIFECYCLE-2, LIFECYCLE-STARTUP-6, LIFECYCLE-MODULE-3, WEB-CORE-STRUCTURE-3

The ordering guarantee that `kekrop-web-core` never accepts a request before the rest of the application is up comes from the loader's own two-pass init-then-started protocol (LIFECYCLE-STARTUP-6, LIFECYCLE-MODULE-3), with no `after()` edge naming another feature, so the mutual-ignorance rule (WEB-CORE-STRUCTURE-3) stays intact.

### WEB-CORE-LIFECYCLE-7 — stopping() sets ready to false first, then stops the server, and when it returns no request is accepted or still being handled
- **kind:** req
- **depends:** WEB-CORE-LIFECYCLE-3, WEB-CORE-SERVER-7, WEB-CORE-SERVER-11, LIFECYCLE-MODULE-9, LIFECYCLE-STARTUP-22

`stopping()` first sets the readiness flag `false` (WEB-CORE-LIFECYCLE-3), so `ready()` is already `false` when the server stop begins, and then stops the prepared server. When it returns normally the port is closed, no connection is accepted and no handler thread is running (WEB-CORE-SERVER-7), so a handler never touches another module after that module's `shutdown()` began (LIFECYCLE-STARTUP-22). In-flight responses are aborted, not awaited (WEB-CORE-SERVER-11). It stops the server whether `started()` succeeded, failed or never ran (LIFECYCLE-MODULE-9). A failing server stop surfaces as the `KekropWebCoreException` of `stop()` and is not swallowed.

### WEB-CORE-LIFECYCLE-8 — shutdown() releases what stopping() did not, still stops the prepared server when stopping() never ran, and is safe after stopping()
- **kind:** req
- **depends:** WEB-CORE-LIFECYCLE-3, WEB-CORE-LIFECYCLE-7, LIFECYCLE-STARTUP-8

`shutdown()` sets the readiness flag `false` and stops the prepared server when `stopping()` has not already stopped it, so a rollback after a failed `init` (where no `stopping()` runs, LIFECYCLE-STARTUP-8) still leaves no server behind. After `stopping()` it is safe: it stops nothing a second time and does not fail on the already-stopped server. A repeated `shutdown()` is likewise safe. When the server stop in `stopping()` failed, the server counts as not stopped and `shutdown()` retries the stop, so the port is still released.

### WEB-CORE-LIFECYCLE-6 — Two web runtimes can coexist in one JVM, and whichever binds the same port second fails with the addressed message
- **kind:** req
- **depends:** WEB-CORE-LIFECYCLE-2, WEB-CORE-SERVER-4, WEB-CORE-REQUEST-9, WEB-CORE-REQUEST-10

A manual `KekropWeb.start(config)` and the loader's `KekropWebModule` on the same configured port: the one that runs second hits the existing bind diagnostic (WEB-CORE-SERVER-4), in both orders. Two runtimes with different ports coexist, each stamping its requests with its own config (WEB-CORE-REQUEST-9); this capability is why the configuration reach is carried on the request and not on a static anchor (WEB-CORE-REQUEST-10).
