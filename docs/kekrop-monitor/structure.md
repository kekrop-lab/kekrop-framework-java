### MONITOR-STRUCTURE-1 — The module lives under org.kekrop.monitor and is the framework's own health, readiness and metrics service port
- **kind:** info
- **depends:** FRAMEWORK-MODULES-5

Root package: `org.kekrop.monitor`. The module is the framework's own health, readiness and metrics service port: a separate, infrastructure-only HTTP port, always on by default and switchable off. It depends on `kekrop-lifecycle` and `kekrop-metrics` only (FRAMEWORK-MODULES-5).
