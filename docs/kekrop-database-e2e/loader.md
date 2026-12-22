### DATABASE-E2E-LOADER-1 — loader-app is the executable proof that the lifecycle loader works on a real classpath against a real PostgreSQL
- **kind:** info

loader-app is the executable proof that `KekropLifecycle.start(...)` (ServiceLoader discovery, derived order, rollback, shutdown) behaves correctly when assembled from real artifacts, not from a hand-built order over fakes. A unit test of `initializeInOrder` against a hand-built list never exercises a real `ServiceLoader` registration, because a fake cannot pass per-test constructor arguments to a discovered provider; so `ServiceLoader` discovery itself, and "a failed `init` leaves no live connection pool behind" against a server that can be asked, need this sandbox. It proves rollback, reverse-order shutdown, mandatory logging and `KekropDatabaseModule` as an ordinary participant together.

### DATABASE-E2E-LOADER-2 — loader-app is a two-module nested reactor of consumer-module and app, seeded like cross-module-app
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-1, DATABASE-E2E-SEEDING-2, DATABASE-E2E-CROSS-2

The parent pom declares `consumer-module` and `app`, both processed by the same invoker configuration with the same isolated `target/it-repo` and `extraArtifacts` list. `kekrop-lifecycle` needs no new entry because it arrives through `kekrop-database-core`'s compile dependency, resolved with its transitive dependencies in runtime scope (DATABASE-E2E-SEEDING-2). It mirrors `cross-module-app`'s shape (DATABASE-E2E-CROSS-2) rather than `sample-app`'s single project.

### DATABASE-E2E-LOADER-3 — consumer-module is a separate artifact because that separateness is the extensibility proof
- **kind:** info

A consumer's own module, one the framework has never heard of, must order itself against a framework module and be discovered with no framework change and no central list edited. A `KekropModule` nested in `app` would still be one compilation unit's code in the test's own classloader, so "discovery" could be an artifact of that. `consumer-module` has its own pom, coordinates `org.kekrop.it.loader:consumer-module` and jar, is installed into `target/it-repo` before `app` compiles, and registers `LoaderConsumerModule` only through its own `META-INF/services/org.kekrop.lifecycle.KekropModule`. Its `after()` names `KekropDatabaseModule.class` (by class, never by string), the only coupling it declares: a compile dependency on `kekrop-database-core` for that class and on `kekrop-lifecycle` for the SPI. Neither framework module names `LoaderConsumerModule` anywhere.

### DATABASE-E2E-LOADER-4 — One KekropLifecycle.start starts the modules in the derived order, logs the resolved set and order, and shutdown reverses it
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-5, LIFECYCLE-STARTUP-12, LIFECYCLE-ORDERING-3

Against a real PostgreSQL, one `start(classLoader, registry)` call starts three modules in the derived order (the monitor first, `KekropDatabaseModule` second, `LoaderConsumerModule` third), and `LoaderConsumerModule`'s `init` observes an already-open database, read through a real `KekropDatabase.get()` call made inside `init`. The lines logged through `KekropLogger`, captured by a recording logging backend, hold the "Resolved N module(s)" and "Startup order" lines naming every module id in the derived order. `handle.shutdown()` runs the reverse order (the consumer first, the database last, read off the same captured lines) and actually closes the database (`KekropDatabase.get()` fails afterwards).

### DATABASE-E2E-LOADER-5 — A consumer module is found by plain ServiceLoader discovery with no module class named at the call site
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1

Calling `KekropModuleLoader.load(classLoader)`, the discovery step `KekropLifecycle.start` uses internally, with no module class named, finds both the database module and `LoaderConsumerModule`.

### DATABASE-E2E-LOADER-6 — A failed second-module init aborts startup naming the module, propagates the exact original failure and closes the database for real
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-7, LIFECYCLE-STARTUP-8, DATABASE-E2E-LOADER-7, DATABASE-CORE-DATABASE-8

`LoaderConsumerModule.failNextInitWith(...)` arms its next `init` to throw. The startup exception names the failing module (`LoaderConsumerModule.ID` is in the message); the cause reaching the caller is the exact instance `init` threw (an `isSameAs` identity check, possible because the module records the instance it is about to throw); and the database is actually closed, measured through the server (DATABASE-E2E-LOADER-7) and never by trusting that `KekropDatabase.get()` throws, which proves only that the in-memory registry entry is gone.

### DATABASE-E2E-LOADER-7 — The closure check counts the server's own backends in pg_stat_activity against a baseline
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-6

`KekropDatabaseModule.shutdown()` closes the core-owned `ConnectionPool` (`closeAll()`), which `abort(Executor)`s every tracked physical connection synchronously (its executor is `Runnable::run`), so a successful rollback severs the TCP connection before `start` returns its exception. `LoaderAppServerProbe` opens its own raw JDBC connection and counts `pg_stat_activity` rows `WHERE datname = current_database() AND usename = current_user`; the counted backends are this test JVM's own. A baseline taken before `start` (normally `1`, the monitor connection itself) must equal the reading after the failure. `awaitBackendConnectionCount` polls up to five seconds only to absorb the server's latency, never to paper over a leak. A module that deregistered itself from the static registry but forgot to close its pool would pass every `get()`-throws check and fail this one, the hazard the filing consumer hit in production (a failed `Tokens.init()` leaving a live pool behind).

### DATABASE-E2E-LOADER-8 — An application that never calls KekropLifecycle.start still opens and closes the database by hand, unaffected by the registered module
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-19

With `consumer-module`'s `KekropModule` registration on the same classpath, the manual path works as before and `LoaderConsumerModule.initCount()` stays `0`, so the manual path and the loader path do not interfere merely by coexisting.

### DATABASE-E2E-LOADER-9 — kekrop-monitor is a runtime dependency of the app module, which is shared infrastructure for later features
- **kind:** info
- **depends:** LIFECYCLE-MODULE-7

`KekropMonitorModule` is discovered through `ServiceLoader` and started by the lifecycle exactly as in a real application, never constructed by hand. The rig sets `monitor.port=0` (ephemeral, `LoaderAppMonitorConfigs`) so parallel forks and jobs never collide on the default `8081`. Because `KekropMonitorModule` is run-first (LIFECYCLE-MODULE-7), the order assertions cover three participants: the monitor first, the database second (no `after()` of its own), the consumer module third, and shutdown in the exact reverse. Every suite registers an ephemeral `KekropMonitorConfig` too.

### DATABASE-E2E-LOADER-10 — LoaderConsumerModule exposes static test hooks, gates and a ready that is false until init finishes and from the moment shutdown begins
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-9

A `ServiceLoader`-discovered provider has no test-visible constructor, so per-test behaviour comes through static members; `reset()` must be called between test methods sharing the one reused fork. `armInitGate()` and `armShutdownGate()` each arm a `CountDownLatch` pair (unarmed by default): the next `init()` or `shutdown()` counts down an "entered" latch a test awaits, then blocks until `releaseInitGate()` or `releaseShutdownGate()`, mirroring `kekrop-monitor`'s own `GateModule` test double, which avoids a flaky `Thread.sleep`. `ready()` is `initialized && !shuttingDown`, so it is false before `init` has finished and from the moment `shutdown()` begins.
