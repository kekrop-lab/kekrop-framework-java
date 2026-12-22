### MONITOR-TESTING-1 — The module is covered by unit tests and by an end-to-end test over a real lifecycle and real HTTP
- **kind:** info
- **depends:** MONITOR-HEALTH-2, MONITOR-MODULE-2

Unit tests cover the configuration record and loader, the module's id, run-first flag, disabled path and config resolution, and the shipped descriptor against the code's defaults. An end-to-end test starts a real `KekropLifecycle` with stub modules (ready, hanging, throwing, gate) and calls the port with the JDK HTTP client on an ephemeral port (`monitor.port=0`) or a free fixed one.
