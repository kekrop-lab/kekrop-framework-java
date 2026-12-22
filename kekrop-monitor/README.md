# `kekrop-monitor`: health and metrics endpoints

Add this module and your application answers three questions on a **separate port**, not on your public API port:
is the process alive (`GET /health/live`), is it ready for traffic (`GET /health/ready`), and what are its metrics
(`GET /metrics`, in the Prometheus text format). It uses the JDK's own HTTP server, so it brings no Jetty and does
not need `kekrop-web`.

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-monitor</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

Nothing else adds it for you. All Kekrop modules must have the same version.

## The shortest working example

Start your application with `KekropLifecycle.start()`. The monitor starts with it, on port `8081`:

```
$ curl localhost:8081/health/live
{"status":"UP"}
$ curl localhost:8081/health/ready
{"status":"UP","checks":{"kekrop-monitor":"UP","kekrop-web":"UP"}}
$ curl localhost:8081/metrics
# HELP http_server_requests_active ...
```

`/health/ready` answers `200` when every running Kekrop module reports itself ready, otherwise `503`. Put the
port behind your network rules: it is meant for your orchestrator and your metrics scraper, and it has no
authentication.

## Annotations

None.

## Settings

Three keys in `kekrop.properties`, each also readable from the environment (e.g. `MONITOR_PORT`):

| Key | Default | Meaning |
|---|---|---|
| `monitor.enabled` | `true` | Whether the port is opened at all. |
| `monitor.port` | `8081` | The TCP port. `0` means "let the OS pick a free port" — for tests and parallel e2e forks. |
| `monitor.check-timeout-seconds` | `2` | How long a single module's own `ready()` call is given before the readiness probe reports it `DOWN`. |

`/health/live` and `/health/ready` are **fixed paths**, not configuration keys.

If you never call `org.kekrop.lifecycle.KekropLifecycle#start`, this module never runs at all — it is
an ordinary `KekropModule` `ServiceLoader` participant, exactly like `kekrop-web-core`/
`kekrop-database-core`.

## What it does not do

* No authentication and no TLS on the monitor port.
* No health details: `/health/ready` shows only module ids and `UP` / `DOWN`, never a reason or a stack trace.
* No other paths: `/health/live`, `/health/ready` and `/metrics` are fixed.

---

The rest of this page is reference.

## `GET /health/live`

Always `200 {"status":"UP"}` as long as the process can answer HTTP at all — no dependency check. This
module is **run-first**: the port opens the moment its own `init()` runs, before any other module's
`init()` starts, so a slow startup elsewhere in your app never makes a live process look dead.

## `GET /health/ready`

Polls every currently running module's own `KekropModule#ready()`, in parallel, each bounded by
`monitor.check-timeout-seconds`. All ready -> `200`; otherwise `503`. Body:

```json
{"status": "DOWN", "checks": {"kekrop-database": "UP", "kekrop-web": "DOWN"}}
```

Nothing but module ids and `UP`/`DOWN` — never a reason, message, version, hostname or stack trace. A
module still not answering when the timeout elapses is reported `DOWN` for that probe; its check keeps
running in the background rather than being abandoned or restarted, so a genuinely hung module cannot
pile up threads across repeated probes.

Any other HTTP method on `/health/live`/`/health/ready` -> `405`; any other path -> `404`.

## `GET /metrics`

Serves the `kekrop-metrics` Prometheus scrape — the same text `KekropMetrics.scrape()` returns, with
its own `Content-Type` (`KekropMetrics.contentType()`), produced fresh on every request; this module
caches nothing of its own. It has no
configuration key of its own: `/metrics` is a fixed path like `/health/live`/`/health/ready`. Any
method other than `GET` -> `405`. A scrape failure answers `500` with an empty body, handled entirely
within this one endpoint so it can never take `/health/live`/`/health/ready` down with it.

## The bound port, in a test

```java
var handle = KekropLifecycle.start();
// ... elsewhere, once your own KekropMonitorModule instance is reachable (e.g. via a test harness that
// constructs it directly with monitor.port=0):
int port = monitorModule.boundPort().orElseThrow();
```

`boundPort()` returns `OptionalInt.empty()` when `monitor.enabled=false`, or before `init()` has run.
