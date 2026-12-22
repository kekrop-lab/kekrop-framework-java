# `kekrop-metrics`: counters, timers and gauges

A small metrics API for your code: count things, time things, expose values. Behind it the framework uses
[Micrometer](https://micrometer.io/) and writes the Prometheus text format, but no Micrometer type appears in the
API, so the engine can change without touching your code. The Kekrop modules use it for their own metrics (HTTP
requests, database pool, mail, scheduler).

You usually get this module without adding it: the web, database and scheduler runtimes bring it. It has no
settings and no annotations. To read the metrics over HTTP add [`kekrop-monitor`](../kekrop-monitor/README.md).

## Add it to your build

Only when you use `KekropMetrics` and no other Kekrop module brings it:

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-metrics</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

All Kekrop modules must have the same version.

## The shortest working example

```java
KekropCounter failedLogins = KekropMetrics.counter("app.logins.failed", "reason", "bad-password");
failedLogins.increment();
```

`GET /metrics` of `kekrop-monitor` then shows `app_logins_failed_total{reason="bad-password"} 1.0`.

## Annotations

None.

## Settings

None. The scrape path and port belong to `kekrop-monitor`.

## What it does not do

* No type of the underlying engine is exposed, so you cannot reach Micrometer through it.
* No bounded-tag check at run time: keeping tag values to a small fixed set is on you (see Tags below).
* No push to a metrics server: the values are read when someone scrapes.

---

The rest of this page is reference.

## Counters, timers, gauges

```java
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.metrics.KekropCounter;
import org.kekrop.metrics.KekropTimer;

// A monotonically increasing count.
KekropCounter failedLogins = KekropMetrics.counter("app.logins.failed", "reason", "bad-password");
failedLogins.increment();
failedLogins.increment(5);   // a negative or non-finite (NaN, infinity) amount throws IllegalArgumentException

// A duration/count distribution.
KekropTimer requestTimer = KekropMetrics.timer("http.server.requests", "method", "GET");
requestTimer.record(Duration.ofMillis(42));
// or, timing a block directly:
String result = requestTimer.record(() -> doWork());

// A value read at scrape time — never pushed by your code.
KekropMetrics.gauge("app.queue.size", () -> queue.size());
```

Names use dot notation (`http.server.requests`); the Prometheus naming (`_total` on a counter,
`_seconds`/`_seconds_count`/`_seconds_sum` on a timer, dots rewritten to underscores) is produced by
the underlying registry — never this API's own concern.

## Tags

Every `tags` parameter is a flat key/value list (`"route", "/orders/{id}", "method", "GET"`); an odd
number of elements is rejected with `KekropMetricsException` before anything is registered.

**Tags must be bounded — this is on you, not enforced at runtime.** A tag value must be drawn from a
small, fixed set (a route template, a status class, a method name) — **never** a raw request path, a
database id, or any other unbounded, user-supplied value. An unbounded tag turns into unbounded label
cardinality, which degrades or crashes a Prometheus scrape endpoint.

## Built-in JVM and process metrics

Registered once, automatically, the moment this module is first touched — no call needed: heap/non-heap
memory, garbage collection, threads, class loading, CPU and process uptime (Micrometer's own standard
binder set).

## The scrape endpoint

```java
String text = KekropMetrics.scrape();       // the current Prometheus exposition text
String type = KekropMetrics.contentType();  // "text/plain; version=0.0.4; charset=utf-8"
```

`kekrop-monitor` calls these two to serve `GET /metrics` — you normally never call `scrape()` yourself
unless you are building your own exposition endpoint.
