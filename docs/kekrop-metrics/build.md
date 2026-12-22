### METRICS-BUILD-1 — micrometer-core and micrometer-registry-prometheus are pinned by one micrometer.version property
- **kind:** info
- **depends:** FRAMEWORK-MODULES-5

The root `pom.xml` `<properties>` holds a single `micrometer.version` property, resolved through the root `<dependencyManagement>`, the same convention the root pom uses for its other pinned versions. `kekrop-metrics` is the only module that declares either Micrometer dependency; every other module reaches metrics only through this module's API (FRAMEWORK-MODULES-5).

### METRICS-BUILD-2 — The Prometheus registry classes live under io.micrometer.prometheusmetrics
- **kind:** info
- **depends:** METRICS-BUILD-1

The `micrometer-registry-prometheus` artifact is built on the new Prometheus Java client (`prometheus-metrics-core`), and its classes (`PrometheusMeterRegistry`, `PrometheusConfig`) are in `io.micrometer.prometheusmetrics`. The separate `micrometer-registry-prometheus-simpleclient` artifact is not used.
