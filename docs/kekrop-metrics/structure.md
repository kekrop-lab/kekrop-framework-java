### METRICS-STRUCTURE-1 — The module lives under org.kekrop.metrics and is the framework's own metrics API
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

Root package: `org.kekrop.metrics`, with no sub-package. The module is a minimal counter, timer and gauge surface with Micrometer as the engine behind it and Prometheus as the exposition format. It ships into the application (always on, like the service port) and depends on no other framework module (FRAMEWORK-MODULES-3).
