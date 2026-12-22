### MONITOR-EXCEPTION-1 — KekropMonitorException is the module's unchecked base exception for a rejected configuration value or a port that fails to open
- **kind:** info
- **depends:** MONITOR-CONFIG-2, MONITOR-CONFIG-3, MONITOR-CONFIG-6, MONITOR-SERVER-4, FRAMEWORK-EXCEPTIONS-1

`KekropMonitorException` extends `RuntimeException` and has a constructor taking a message and one taking a message and a nullable cause. It is thrown by `KekropMonitorConfig` (MONITOR-CONFIG-2, MONITOR-CONFIG-3), by `KekropMonitorConfigLoader` for an unparseable value (MONITOR-CONFIG-6) and by `KekropMonitorServer.open` when binding fails (MONITOR-SERVER-4). Checked exceptions are deliberately rejected across this surface, the same `SQLException` lesson `KekropDatabaseException` and `KekropWebCoreException` document: one checked member in an otherwise unchecked API forces try/catch ceremony everywhere. The `Kekrop`-prefixed name follows the cross-module convention (FRAMEWORK-EXCEPTIONS-1).
