### MONITOR-DESCRIPTOR-1 — The shipped config-key descriptor declares exactly the three monitor keys with the code's defaults
- **kind:** req
- **depends:** MONITOR-CONFIG-1, MONITOR-SERVER-3, LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-DESCRIPTOR-2

`META-INF/kekrop/config-descriptor.properties`, read through `KekropConfigDescriptorReader` from the real class path, declares exactly `monitor.enabled`, `monitor.port` and `monitor.check-timeout-seconds` among the `monitor.` keys, and each declared default equals the string form of the matching `KekropMonitorConfig.DEFAULT_*` constant. No other configuration key ships: `kekrop-metrics` defines none and the scrape path is the fixed constant of MONITOR-SERVER-3.

### MONITOR-DESCRIPTOR-2 — No monitor key is flagged secret and every key carries a non-blank type and description
- **kind:** req
- **depends:** MONITOR-DESCRIPTOR-1

For every `monitor.` descriptor entry, `secret()` is false and both `type()` and `description()` are non-blank.

### MONITOR-DESCRIPTOR-3 — The descriptor is data discovered by the lifecycle reader
- **kind:** info
- **depends:** MONITOR-DESCRIPTOR-1, MONITOR-MODULE-7, LIFECYCLE-DESCRIPTOR-1

The descriptor is discovered by `org.kekrop.lifecycle.KekropConfigDescriptorReader` at the fixed resource name `META-INF/kekrop/config-descriptor.properties`. It declares types `boolean` and `int` and one description per key. The module also registers `KekropMonitorModule` in `META-INF/services/org.kekrop.lifecycle.KekropModule` (MONITOR-MODULE-7).
