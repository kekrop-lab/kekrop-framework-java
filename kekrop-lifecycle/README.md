# `kekrop-lifecycle`: start and stop your application's modules in order

`KekropLifecycle.start()` finds every Kekrop module on your classpath (the web server, the database, the mail
sender, the scheduler, ...), starts them in the right order, and gives you a handle to stop them again in the
reverse order. Nothing is registered by hand: a module is found because its jar says so. If one module fails to
start, the ones that already started are shut down again and you get an exception that names the failing one.

It also reads the settings of all modules from one place, `kekrop.properties`, and logs the value in force for
every key at startup (secrets are shown as `****`).

You rarely add this module yourself: every runtime module brings it. Add it when you write your own module, or
when you call `KekropLifecycle` and nothing else brings it.

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-lifecycle</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

All Kekrop modules must have the same version. It depends on `kekrop-logger` only.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

```java
package com.example;

import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;

public final class Main {

    public static void main(String[] args) throws InterruptedException {
        KekropLifecycleHandle handle = KekropLifecycle.start();                // every module on the classpath starts
        Runtime.getRuntime().addShutdownHook(new Thread(handle::shutdown));    // Ctrl-C and kill stop them again
        Thread.currentThread().join();                                         // only without a web server: keeps the process alive
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar` (the `package-app` execution of the
[plugin](../kekrop-maven-plugin/README.md) makes `target/app/`).

**Stopping a long-running program.** Kekrop installs **no** shutdown hook of its own. Without the second line of
`main`, Ctrl-C and `kill` end the JVM and the modules are not stopped. `handle.shutdown()` stops the work, then
releases the resources, in the reverse order of the start; a program that ends by itself calls it as its last line
instead. A web server keeps the process alive; a program without one (a scheduler, a mail sender) needs the third
line, or its background threads, which do not hold the process open, end with it.

Without an SLF4J provider the `Stopping module ...` lines may be missing from the log although the shutdown ran: add
one, as the next paragraph says.

Without an SLF4J provider (for example `slf4j-simple`) the startup lines still appear, through
`java.util.logging`; see the [`kekrop-logger` README](../kekrop-logger/README.md).

## Annotations

None. A module is a class that implements `KekropModule`, listed in `META-INF/services` (see below).

## Settings

The module has no settings of its own. It provides `kekrop.properties`: one file on the classpath, with every
module's keys under its own prefix (`web.port`, `database.url`, ...). An environment variable always wins over the
file (`web.port` is `WEB_PORT`: dots and dashes become `_`, upper case), and the file wins over the default. At most
one `kekrop.properties` may be visible on the classpath; a second one fails the startup and names both places.
`mvn kekrop:config-example` writes `target/kekrop.properties.example` with every key of every module on your
classpath.

## What it does not do

* **No dependency injection.** The registry holds objects your application already made; nothing is created,
  scanned or injected.
* **No required path.** An application that never calls `KekropLifecycle` can still compose its modules by hand.
* **No shutdown rollback.** A failed `shutdown()` of one module stops the shutdown at that point (a failed startup
  does roll back).
* **No timeouts of its own** on a module's `init()` or `stopping()`.

---

The rest of this page is reference for people who write their own module or read the settings in code.

## 1. Declare a module

Implement `KekropModule`: give it an identity, read whatever configuration it needs out of the
registry `init` receives, and release what it acquired in `shutdown` (defaulted to a no-op — declare
nothing if there is nothing to close):

```java
package com.example.auth;

import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

public final class AuthModule implements KekropModule {

    public static final String ID = "auth";

    private SigningService signingService;

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        AuthConfig config = registry.get(AuthConfig.class, ID);
        signingService = SigningService.start(config.signingKey());
    }

    @Override
    public void shutdown() {
        if (signingService != null) {
            signingService.stop();
        }
    }
}
```

`registry.get(type, requestedBy)` throws `KekropMissingRegistryEntryException`, naming both the type
and `requestedBy`, when the application never put an entry for it — a required dependency fails loudly
rather than surfacing as a later `NullPointerException`. For a value whose absence is a legitimate
configuration rather than a misconfiguration, use `registry.tryGet(type)` instead, which returns an
`Optional` and never throws — see `KekropDatabaseModule` in `kekrop-database-core` (linked at the
bottom of this file) for a real module using both reads in the same `init`.

## 2. Register it via `ServiceLoader`

The loader discovers modules the same way `kekrop-engine` discovers handlers: a
`META-INF/services/org.kekrop.lifecycle.KekropModule` resource, one fully-qualified implementation
class name per line, shipped inside the module's own artifact:

```
com.example.auth.AuthModule
```

Nothing else registers a module — there is no allow-list and no central file listing every
participant, by design. This is also why `KekropLifecycle.start`
always logs the resolved set and the derived order: that line is what makes an unexpected participant
visible.

## 3. Start and stop

The application fills a `KekropModuleRegistry` with whatever configuration its modules will read, then
calls `KekropLifecycle.start` once, after every relevant class is already on `classLoader`'s classpath:

```java
KekropModuleRegistry registry = KekropModuleRegistry.builder()
        .put(AuthConfig.class, new AuthConfig(signingKey))
        .put(KekropDatabaseConfig.class, databaseConfig) // any other participating module's own config
        .build();

KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);

// ... application runs ...

handle.shutdown();
```

`start` discovers every `KekropModule` on the given class loader, derives a startup order from their
declared `after()` edges, logs the resolved set and the order, then initializes each module in that
order. The returned `KekropLifecycleHandle` is the application's own handle for the mirrored,
reverse-order two-pass `stopping()`/`shutdown()` later — calling `KekropLifecycle.start` is never mandatory: an application
that never calls it keeps composing its modules by hand exactly as before, and can mix the two freely
(a module driven by the loader alongside one wired by hand).

## 4. Ordering modules with `after()`

A module that must come up after another names it by **class**, never by string — a typo in a string
reference would silently reorder startup, while a class reference cannot be mistyped:

```java
@Override
public @NotNull Set<Class<? extends KekropModule>> after() {
    return Set.of(KekropDatabaseModule.class);
}
```

The default is an empty set: no ordering constraint. `after()` expresses relative ordering only, never
a presence requirement — naming a class no discovered module implements is not by itself an error (the
loader drops and warns about an `after()` target nobody discovered); a cycle or a duplicate concrete
module class fails discovery before any `init` runs at all.

## 5. Failure handling: rollback vs. fail-fast shutdown

**Startup rolls back.** If a module's `init` throws, `KekropLifecycle.start` aborts the whole startup
and rolls back every already-initialized module, in reverse order, calling each one's `shutdown()` (after a
failed `started()` a `stopping()` pass over the same modules comes first, since only then has anything been
started). The
thrown `KekropLifecycleException` carries the original failure as its cause; a failure raised by a
module's own `shutdown()` during that rollback is attached via `addSuppressed` instead of replacing the
original cause, and rollback keeps going through the remaining modules regardless.

**Shutdown does not.** `KekropLifecycleHandle#shutdown()` runs two passes (see
[§6a](#6a-stopping-stop-the-work-before-anything-is-released)). The `shutdown()` pass is deliberately
fail-fast, unlike rollback: a module's `shutdown()` throwing propagates immediately, leaving any modules still earlier in the reverse
order un-shut-down. Rollback exists to undo a startup that never actually succeeded, so it accumulates
failures rather than stopping; an ordinary shutdown tears down a run that genuinely started, and the
SPI does not invent an aggregation contract nobody asked for there.

## 6. `started()`: a second pass, once every module is up

`init(registry)` order alone cannot express "come up only once every other module is up" — a module is
only guaranteed to run after another when it names that module in `after()`, and forcing that edge just
to get this ordering would give two features a dependency neither is supposed to have (the motivating
case: a web-serving module's HTTP port must not open before a database module has finished coming up,
yet neither may depend on the other). `KekropModule` has a third, optional method for exactly that
window:

```java
@Override
public void started() {
    server.open(port);
}
```

`started()` defaults to a no-op, so a module written before this method existed needs no change to keep
working. `KekropLifecycle.start` runs it in a second pass, over the same derived order `init` already
ran in, only once every module's `init` has succeeded. A module whose `started()` throws is rolled back
exactly like a failed `init` (§5): unlike a module that never finished `init`, this one already came up
and may hold whatever `init` acquired, so it is rolled back together with every other already-initialized
module, in reverse order, with the same suppressed-exception accumulation.

## 6a. `stopping()`: stop the work before anything is released

`KekropModule` has a fourth, optional method for ending a module's work without yet releasing its
resources:

```java
@Override
public void stopping() {
    // stop accepting work, end background threads, stop scheduled runs
}
```

`stopping()` defaults to a no-op. `KekropLifecycleHandle#shutdown()` calls it on **every** module, in the
reverse of the startup order, and only once every `stopping()` has returned does it call `shutdown()` on
every module (same reverse order). So a module's background work (a sender thread, a scheduled job, a
request handler) has ended before any module releases a pool, a connection or a port it may still use.
`stopping()` must be safe to call when `started()` never ran or failed. A `RuntimeException` from a
`stopping()` is logged as a warning naming the module and the stop pass continues, so the resources are
still released; an `Error` propagates at once. `shutdown()` of a module therefore releases resources only
and may assume its own `stopping()` already ran (except after a failed `init`, where no `stopping()` runs).

## 7. Shared configuration: `KekropConfigSource`

A module reading its own configuration — from inside `init(registry)`, when the registry carries no
entry for it, or from an application that never calls `KekropLifecycle.start` at all — has a ready-made
source instead of inventing its own file/environment convention:

```java
KekropConfigSource config = KekropConfigSource.load(getClass().getClassLoader(), "auth");
String signingKey = config.get("signingKey", "dev-signing-key");
```

One shared `kekrop.properties` file on the classpath carries every module's settings together under a
`prefix.key` convention (e.g. `database.pool-size`); a source built with a given `prefix` reads only its
own keys, so two modules never collide on the same file key. Each key resolves in a fixed, three-step
precedence and no other: an environment variable first (`prefix.key` mapped by replacing every `.` and
`-` with `_` and upper-casing the result — `database.pool-size` reads from `DATABASE_POOL_SIZE`), then the file entry, then the `defaultValue` passed to `get(key, defaultValue)`. The environment
step exists because of secrets: the file lives in the repository, so a production password cannot, and
is therefore supplied from the environment at deploy time instead. A missing `kekrop.properties` file is
tolerated, never an error — an application supplying every value through the environment needs no file
at all. **Two file keys that map to the same environment variable name are refused at load time**
(`KekropLifecycleException`, naming both keys) — the check runs over the whole file, not only the
reading source's own prefix — and the hyphenated variable name is never read as a fallback.

**At most one `kekrop.properties` may be visible on the classpath.** `load` enumerates every
location the class loader reports, not just the first match: the same location reported twice (one
directory or jar on the classpath twice) is one file, but more than one *distinct* location fails at load
with `KekropLifecycleException`, naming every location found — a whole set of settings silently lost to
classpath order is exactly the failure mode this refusal exists to close. An administrator overrides
through environment variables instead of a second file. **Consequence for tests:** a consumer can no
longer keep a second `kekrop.properties` in `src/test/resources` next to one in `src/main/resources` on
the same test classpath — both become visible to the same class loader and trip the refusal; use the
explicit `load(classLoader, prefix, environment)` input, or a class loader serving only the resource
under test, for a test-specific value instead.

`load` also logs one line per call, naming whether the file was found — and, when it was, the classpath
location of the file actually read — plus how many of that module's own file-declared keys were
overridden from the environment; see `KekropConfigSource`'s own Javadoc for the exact wording. For a real
module reading its configuration this way, see `KekropDatabaseModule` in
[`kekrop-database-core`](../kekrop-database-core/README.md).

## 8. Declaring config keys: `KekropConfigKeyDescriptor`

A module that reads `kekrop.properties` through `KekropConfigSource` can additionally *declare* its own
keys, so an application never has to read that module's own source to find out what it can override. Ship one `META-INF/kekrop/config-descriptor.properties` resource in the module's jar — four
suffixed properties per declared key, `type`/`default`/`description`/`secret`:

```properties
web.port.type=int
web.port.default=8080
web.port.description=The HTTP port the server listens on.
web.port.secret=false
```

`KekropConfigDescriptorReader.load(classLoader)` discovers every such resource across every module on the
classpath (`ClassLoader#getResources`, the same "no central registration list" idiom `KekropModuleLoader`
already uses for `META-INF/services/...`) and returns the full set as `KekropConfigKeyDescriptor` records
— failing fast, before returning anything, on a malformed descriptor (an unrecognized property, a key
missing one of the four fields, a blank `type`/`description`, or a `secret` value that is not exactly
`true` or `false`) or on the same key declared at two distinct locations.

**`KekropLifecycle.start` logs the effective settings once**, after discovery and before the first
module's `init()` runs: every declared key, grouped by module (the key's own prefix), its effective
value and where that value came from — `environment`, `kekrop.properties`, or `default`:

```
config[database]: database.password = **** (environment)
config[web]: web.port = 9090 (kekrop.properties)
```

A key flagged `secret` always shows `****` for its value — the source is still shown even then. A
`kekrop.properties` entry declared by no module is logged as a warning ("unknown key — typo?"), never
failing startup; the environment itself is never scanned for an unknown entry, since it legitimately
holds variables no descriptor could ever enumerate in advance.

A module wanting to know one key's effective value *and* its source directly — not only through the
startup log — reads `KekropConfigSource#resolveWithSource(key, defaultValue)` instead of `get`.

## 9. Readiness, run-first modules, and `KekropRunningModules`

Two more `KekropModule` members, both `default` and safe to leave unimplemented:

```java
@Override
public boolean ready() {
    return signingService != null && signingService.isRunning();
}
```

* **`ready()` defaults to `true`.** It is an honesty contract, not a mechanism: this SPI itself adds no
  polling, timeout or aggregation over it — that is `kekrop-monitor`'s job
  ([`kekrop-monitor/README.md`](../kekrop-monitor/README.md), `GET /health/ready`), which polls every
  running module's `ready()` in parallel and answers `503` unless all report `true`. A module with
  nothing meaningful to check (no external dependency, no warm-up phase) is right to leave it at the
  default; a module wrapping a connection pool or a slow warm-up should override it — see
  `KekropDatabaseModule` in [`kekrop-database-core`](../kekrop-database-core/README.md) for a real
  connection-pinging implementation.
* **`first()` defaults to `false`.** A module answering `true` is initialized before, and shut down
  after, every other module — implemented as a synthetic ordering edge into the SAME `after()` graph
  (§4), so a run-first module whose own `after()` names a non-run-first module fails through the
  identical cycle-detection path, never a second failure mode. `kekrop-monitor` is the framework's own
  run-first module: its health port must answer `/health/live` from the very start of startup, including
  while some other module's `init()` is still running.
* **`KekropRunningModules`** is a read-only, live view of every module the lifecycle currently holds,
  reachable from inside your own `init(registry)` via `registry.get(KekropRunningModules.class, id())`
  — never a new parameter on `KekropModule#init`. `entries()` returns one `Entry` (`id()` + a live
  call-through to that module's own `ready()`, never snapshotted) per module, in the derived startup
  order; `Entry` exposes nothing else, so nothing reachable from it can call `init()`/`started()`/
  `shutdown()` on another module. This is exactly how `kekrop-monitor` polls every other module's
  readiness without depending on any of them at compile time.
