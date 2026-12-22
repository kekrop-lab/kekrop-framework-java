### DATABASE-E2E-METRICS-1 — GET /metrics answers 200 with the fixed Prometheus content type and a body that parses cleanly
- **kind:** req
- **depends:** METRICS-SCRAPE-3, METRICS-SCRAPE-6

`GET /metrics` is requested on the monitor port (`monitor.port=0`, the ephemeral-port convention of every suite here) of the lifecycle-started `loader-app`, which answers status `200`, `Content-Type` equal to `KekropMetrics.contentType()` and a body that `PrometheusTextFormatParser` parses; a `PrometheusTextFormatParseException` fails the test outright and is never merely logged.

### DATABASE-E2E-METRICS-2 — Database operations are counted per operation and outcome, and the pool gauges stay within the configured maximum
- **kind:** req
- **depends:** DATABASE-E2E-METRICS-1, DATABASE-CORE-METRICS-2, DATABASE-CORE-METRICS-5

After one insert, one update, two selects (a read-back and a post-delete confirmation, itself a `select` in `CrudExecutor`'s operation vocabulary) and one delete against `MetricsProbe` (table `metrics_probe`), `db_client_operations_seconds_count{operation=...,outcome="success",table="metrics_probe"}` reads `1.0` for insert, update and delete and `2.0` for select. `db_pool_connections_active{pool="default"}` is at most `db_pool_connections_max{pool="default"}`, which equals `KekropDatabaseConfig.DEFAULT_POOL_SIZE`.

### DATABASE-E2E-METRICS-3 — The built-in JVM and process metric families are present in the scrape
- **kind:** req
- **depends:** METRICS-SCRAPE-2, DATABASE-E2E-METRICS-1

Families whose names start `jvm_memory`, `jvm_threads` and `process_uptime` (or `process_start`) are present.

### DATABASE-E2E-METRICS-4 — A counter recorded through the public KekropMetrics API appears at the exact recorded count
- **kind:** req
- **depends:** METRICS-SCRAPE-1, DATABASE-E2E-METRICS-1

A counter recorded directly through `KekropMetrics.counter(...)`, the API an application uses, appears as `app_probe_recorded_total{source="metrics-endpoint-it"}` with value `2.0`, the count this test recorded.

### DATABASE-E2E-METRICS-5 — Every db_ series carries only label values from the framework's fixed bounded vocabulary
- **kind:** req
- **depends:** METRICS-TAGS-3, DATABASE-E2E-METRICS-1

Each label of a `db_*` sample draws from an explicit small allow-list: `operation` in insert, update, delete, select; `outcome` in success, error; `table` in `metrics_probe`; `pool` in `default`; any other label key fails. Never the entity's numeric id, a raw SQL fragment or another parameter value.

### DATABASE-E2E-METRICS-6 — A hand-written grammar-based parser reads the Prometheus text format because the available libraries only write it
- **kind:** info

The libraries on the classpath do not parse the text exposition format back into samples: `io.prometheus:prometheus-metrics-exposition-formats` (transitively through `kekrop-metrics`'s `micrometer-registry-prometheus`) and the classic `io.prometheus:simpleclient_common` ship writers only. `org.kekrop.it.prometheus.PrometheusTextFormatParser` is therefore a small, dependency-free, hand-written grammar-based parser (HELP and TYPE lines, names, labels with escaping, `+Inf`, `-Inf`, `NaN`, optional timestamp); its unit suite runs under the ordinary `test` phase.

### DATABASE-E2E-METRICS-7 — The parser is reused by copying its package and not by a build dependency
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-4

Every `kekrop-*-e2e` sandbox is a standalone invoker project, never a reactor sibling of another (DATABASE-E2E-SANDBOX-4), so `kekrop-web-e2e` reuses the parser by porting the whole `org.kekrop.it.prometheus` package verbatim into its own test tree, the same duplication convention as `SchemaResetExtension` and `SampleItConnectionConfig`. The package is deliberately rig-agnostic, with no `kekrop-database-e2e`-specific type in it, so the port is a plain copy.

### DATABASE-E2E-METRICS-8 — The loader-app's app module carries the rig's first table entity, MetricsProbe, for the metrics scenario
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-9

`MetricsProbe` is built with the real `kekrop-maven-plugin` and `kekrop-database-handler` codegen, wired like `sample-app`'s `Product`, purely so the metrics scenario can drive genuine insert, update, select and delete calls through `CrudExecutor` and observe the resulting metrics over `GET /metrics`. Every other suite in `loader-app` still needs no codegen of its own.
