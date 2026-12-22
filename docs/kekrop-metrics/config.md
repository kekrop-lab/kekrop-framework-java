### METRICS-CONFIG-1 — The module ships no config-key descriptor resource
- **kind:** req

The module's own class path carries no `META-INF/kekrop/config-descriptor.properties` resource, so it declares no configuration key; its `src/main` holds Java sources only.

### METRICS-CONFIG-2 — The scrape path and the serving port belong to kekrop-monitor
- **kind:** info
- **depends:** METRICS-CONFIG-1, MONITOR-CONFIG-1, MONITOR-SERVER-3

The scrape path (the fixed `/metrics`) and the serving port (`monitor.port`) are `kekrop-monitor`'s own concern (MONITOR-CONFIG-1, MONITOR-SERVER-3).
