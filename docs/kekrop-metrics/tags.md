### METRICS-TAGS-1 — A counter call with an odd number of tag elements throws KekropMetricsException
- **kind:** req
- **depends:** METRICS-API-2

Every `tags` varargs parameter is a flat key/value list (`"route", "/orders/{id}", "method", "GET"`). `KekropMetrics.counter(name, tags...)` with an odd number of elements throws `KekropMetricsException`.

### METRICS-TAGS-2 — A timer or gauge call with an odd number of tag elements throws KekropMetricsException and registers nothing
- **kind:** req
- **depends:** METRICS-TAGS-1

`KekropMetrics.timer(name, tags...)` and `KekropMetrics.gauge(name, supplier, tags...)` with an odd number of tag elements throw `KekropMetricsException` before anything is registered: the metric name is absent from a later scrape. The message states the number of elements.

### METRICS-TAGS-4 — An empty tags array is valid and registers the meter without labels
- **kind:** req
- **depends:** METRICS-TAGS-1

`counter`, `timer` and `gauge` called with an empty `tags` array register the meter without labels.

### METRICS-TAGS-3 — Tag hygiene is the caller's responsibility: a tag value must come from a small bounded set
- **kind:** info
- **depends:** METRICS-TAGS-1

A tag value must be a route template, a status class, a method name or the like, never a raw request path, a database id or any other unbounded, user-supplied value: unbounded values mean unbounded label cardinality, which degrades or crashes a Prometheus scrape. `KekropMetrics` validates only the shape of the tags (METRICS-TAGS-1); it cannot and does not police cardinality, which only the caller, knowing what the value represents, can judge.
