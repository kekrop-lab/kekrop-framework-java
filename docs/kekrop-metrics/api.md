### METRICS-API-1 — KekropMetrics is a static-shaped facade over one process-global registry, with no wiring
- **kind:** info
- **depends:** MONITOR-METRICS-1, WEB-CORE-METRICS-1, DATABASE-CORE-METRICS-1

`KekropMetrics` needs no wiring, no `KekropModule` registration and no `open()` or `close()`, because metrics are always on. It owns a single `PrometheusMeterRegistry`, created at class-initialization time and held for the whole process. Its consumers are the monitor's scrape endpoint (MONITOR-METRICS-1), the web runtime (WEB-CORE-METRICS-1) and the database runtime (DATABASE-CORE-METRICS-1).

### METRICS-API-2 — A counter adds each increment to its running value
- **kind:** req
- **depends:** METRICS-API-1

`KekropMetrics.counter(name, tags...)` returns a `KekropCounter`. `increment()` adds one and `increment(amount)` adds `amount`; the sum is what a later scrape reports for that name and tag set, for example 1 plus 2.0 reads as 3.0.

### METRICS-API-3 — Asking again for the same counter name and tags returns a handle on the same underlying counter
- **kind:** req
- **depends:** METRICS-API-2

Two `counter(name, tags...)` calls with an identical name and identical tags create no second counter: increments made through either handle accumulate into one value in the scrape.

### METRICS-API-4 — A timer counts one occurrence per recorded duration and returns a timed block's result
- **kind:** req
- **depends:** METRICS-API-1

`KekropMetrics.timer(name, tags...)` returns a `KekropTimer`. `record(Duration)` and `record(Supplier)` each count one occurrence in the timer's scrape count; `record(Supplier)` runs the block, times it and returns the block's own result.

### METRICS-API-5 — record(Runnable) runs the block and counts one occurrence
- **kind:** req
- **depends:** METRICS-API-4

`KekropTimer.record(Runnable)` runs the block, times it and adds one occurrence to the timer's scrape count, as `record(Supplier)` does.

### METRICS-API-10 — Two timer calls with an identical name and tags share one underlying timer
- **kind:** req
- **depends:** METRICS-API-4, METRICS-API-3

Occurrences recorded through two handles obtained from `timer(name, tags...)` with an identical name and identical tags accumulate into one scrape count, as for counters (METRICS-API-3).

### METRICS-API-11 — The handles forward to the Micrometer meters
- **kind:** info
- **depends:** METRICS-API-5, METRICS-API-10

The counter and timer handles forward each `increment` and `record` overload to the underlying Micrometer meter. The identity rules above rest on Micrometer's idempotent registration.

### METRICS-API-6 — A counter only grows: an increment by a negative or non-finite amount is refused and leaves it unchanged
- **kind:** req
- **depends:** METRICS-API-2

An increment by a negative amount, or by an amount that is not a finite number (NaN or an infinity), is rejected with `IllegalArgumentException` and the counter keeps its value. Zero and positive finite amounts are added as METRICS-API-2 states. `KekropCounter` declares only `increment()` and `increment(double)`: no `decrement` and no `reset` method.

### METRICS-API-12 — A value that must go down or be reset is a gauge, not a counter
- **kind:** info
- **depends:** METRICS-API-6, METRICS-API-7

The counter is monotonic by design, so there is deliberately no `decrement` and no `reset`; such a value is a gauge (METRICS-API-7).

### METRICS-API-7 — A gauge's value is read from its supplier at every scrape, never pushed by the caller
- **kind:** req
- **depends:** METRICS-API-1

`KekropMetrics.gauge(name, valueSupplier, tags...)` registers a gauge whose reported value is the supplier's current value (converted through `Number.doubleValue()`) each time `scrape()` runs: a value changed between two scrapes shows in the second.

### METRICS-API-8 — Registering an already registered gauge name and tags is ignored and the first supplier keeps reporting
- **kind:** req
- **depends:** METRICS-API-7

A second `gauge` call for an identical name and tag set neither replaces the supplier nor stops the first one from reporting: the scrape keeps the first supplier's values, even after a garbage collection when the caller kept no reference to that first supplier.

### METRICS-API-9 — Tag order does not make a second gauge registration a different gauge
- **kind:** req
- **depends:** METRICS-API-8

Registering a gauge with the tags `"a", "1", "b", "2"` and then again, with another supplier, with the tags `"b", "2", "a", "1"` is a re-registration of the same gauge (METRICS-API-8): the scrape keeps the first supplier's values, even after a garbage collection.

### METRICS-API-13 — The facade holds every gauge supplier strongly because Micrometer holds it weakly
- **kind:** info
- **depends:** METRICS-API-9

Micrometer's `Gauge` builder samples the supplier through a weak reference, so a caller that registers a gauge and keeps no reference of its own would otherwise see the gauge silently stop reporting once the supplier was collected. The facade keeps a strong reference to the first supplier of every gauge, keyed by the name plus the tags sorted by key and then value, in agreement with Micrometer's tag-order-insensitive meter identity.

### METRICS-API-14 — A timed block that fails is still counted once
- **kind:** req
- **depends:** METRICS-API-4, METRICS-API-5

A timed block that throws is still counted as one occurrence in the timer's scrape count; the failure itself is not swallowed.

### METRICS-API-15 — A gauge supplier that returns null or throws reports NaN and never fails the scrape
- **kind:** req
- **depends:** METRICS-API-7

When the supplier of a registered gauge returns `null` or throws at scrape time, `scrape()` still returns the Prometheus text, and that gauge's series reads `NaN`; the other metrics are unaffected.

### METRICS-API-16 — KekropMetrics may be called from any thread
- **kind:** info
- **depends:** METRICS-API-1

The registry is one process-global Micrometer registry, and the strong references to gauge suppliers sit in a concurrent map, so `counter`, `timer`, `gauge` and `scrape` need no external synchronization.
