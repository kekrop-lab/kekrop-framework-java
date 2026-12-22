### DATABASE-CORE-MODULE-1 — KekropDatabaseModule declares the database as an ordinary lifecycle participant with no ordering constraint
- **kind:** info

`KekropDatabaseModule` (root package) is an ordinary `org.kekrop.lifecycle.KekropModule` of the `kekrop-lifecycle` module init SPI, with no privileged wiring and no special-casing ahead of any consumer's module. Its `id()` is `"kekrop-database"` (`ID`). It overrides no `after()`: it comes up first among a chain that names it by having nothing to wait for. A consumer's module that must follow the database names `KekropDatabaseModule` in its own `after()`, never the reverse, and never through a framework-side registration list.

### DATABASE-CORE-MODULE-2 — The module is discovered through a hand-written services file, not Google Auto Service
- **kind:** req
- **depends:** DATABASE-CORE-MODULE-1

`META-INF/services/org.kekrop.lifecycle.KekropModule` lists `org.kekrop.database.core.KekropDatabaseModule`, so `ServiceLoader` finds it. A processor such as Auto Service would be an extra build-time dependency for a single provider line.

### DATABASE-CORE-MODULE-3 — init takes the config from the registry first, then the shared config source, else fails with an addressed exception
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-10, LIFECYCLE-CONFIG-1

The module takes its database configuration from the module registry first, then from the shared config source (environment over file, prefix `database`). When neither supplies one, startup fails with the registry's addressed missing-entry exception naming the module as the requester: never a bespoke message and never a silent start on defaults for a value with none (`url`).

### DATABASE-CORE-MODULE-4 — init opens with an injected DataSource when the registry has one and otherwise builds and owns its pool
- **kind:** req
- **depends:** DATABASE-CORE-MODULE-3

When the registry carries a ready-made `DataSource` the module opens the database on it and does not own it; otherwise it builds and owns its pool. A ready-made `DataSource` is the one live service the registry may carry.

### DATABASE-CORE-MODULE-5 — shutdown closes exactly the database init opened and is a no-op before init
- **kind:** req
- **depends:** DATABASE-CORE-MODULE-4

Shutdown closes exactly the database `init` opened, so the loader's reverse-order shutdown really closes it, and is a no-op before `init`. An injected `DataSource` is never closed by this module.

### DATABASE-CORE-MODULE-6 — Loader-driven and manual opens under the same name fail loudly in either order
- **kind:** req
- **depends:** DATABASE-CORE-MODULE-5, DATABASE-CORE-DATABASE-2

An application that never calls `KekropLifecycle.start` keeps opening by hand, and `open`, `get` and `close` are untouched by this class. When both a manual `open(config)` and the loader (driving `init`) use one `KekropDatabaseConfig.name()`, whichever runs second hits the duplicate-name fail-fast with a `KekropDatabaseException` naming the clash. A migrating consumer stops opening by hand under that name, or gives a deliberately independent second database a distinct name.

### DATABASE-CORE-MODULE-7 — ready() is false before init and from the start of shutdown and otherwise pings a pooled connection for one second
- **kind:** req
- **depends:** LIFECYCLE-MODULE-6, MONITOR-READINESS-1

`ready()` first reads the `volatile` flag `shutdown()` sets FIRST, before closing, so a concurrent poller never sees a stale "ready", then the `database` field (`null` before `init`); otherwise it runs `KekropDatabase.withConnection(c -> c.isValid(1))`, `READY_PING_TIMEOUT_SECONDS = 1`, and is true only for a valid connection. Any `RuntimeException`, such as the borrow failing or the ping throwing (wrapped as `KekropDatabaseException`), is "not ready" and never rethrown. No separate "started" flag is read: `ready()` is itself the readiness state.

### DATABASE-CORE-MODULE-8 — The ping timeout is below the monitor's own check timeout and reuses withConnection
- **kind:** info
- **depends:** DATABASE-CORE-MODULE-7

Fixed 1 s, below `kekrop-monitor`'s default `monitor.check-timeout-seconds` of 2 s, so a slow database reads as DOWN from this module's own ping rather than making the monitor's outer check look hung; the module reads no `monitor.*` key and only `kekrop-monitor` ever does. `withConnection` is reused so the borrow and release lifecycle is that of every other operation and works for an owned pool and an injected `DataSource` alike.

### DATABASE-CORE-MODULE-9 — The database and shutdown flags are volatile because ready() is called from another thread
- **kind:** info
- **depends:** DATABASE-CORE-MODULE-7

`init` and `shutdown` run sequentially on one thread, but `ready()` is polled concurrently from a different thread, typically one already running before `init` (`kekrop-monitor` is a run-first module with no `Thread.start()` happens-before edge). Without `volatile`, even the initial write of `database` might never be visible.
