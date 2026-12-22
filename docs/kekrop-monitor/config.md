### MONITOR-CONFIG-1 — Without overrides the monitor is enabled on port 8081 with a 2-second readiness check timeout
- **kind:** req

`KekropMonitorConfig.defaults()` is `enabled` true, `port` 8081, `checkTimeoutSeconds` 2, and the same values are the `DEFAULT_ENABLED`, `DEFAULT_PORT` and `DEFAULT_CHECK_TIMEOUT_SECONDS` constants. `KekropMonitorConfigLoader.load` returns exactly these defaults when no `kekrop.properties` file is on the class path and the environment sets nothing.

### MONITOR-CONFIG-2 — A port is 0 or in 1..65535 and any other port throws KekropMonitorException
- **kind:** req
- **depends:** MONITOR-CONFIG-1

`new KekropMonitorConfig(enabled, port, timeout)` accepts port `0` (the OS picks a free ephemeral port, used by tests and parallel e2e forks) and every port up to 65535. A negative port or a port above 65535 throws `KekropMonitorException` whose message names the offending value.

### MONITOR-CONFIG-3 — A check timeout that is not strictly positive throws KekropMonitorException
- **kind:** req
- **depends:** MONITOR-CONFIG-1

`new KekropMonitorConfig(...)` with `checkTimeoutSeconds` zero or negative throws `KekropMonitorException`. The same exception, naming `checkTimeoutSeconds`, comes out of `KekropMonitorConfigLoader` when a parseable but invalid value is configured: the loader does not bypass the record's validation.

### MONITOR-CONFIG-4 — The loader reads monitor.enabled, monitor.port and monitor.check-timeout-seconds from kekrop.properties
- **kind:** req
- **depends:** MONITOR-CONFIG-1

Values under the `monitor` prefix are parsed into the record: `monitor.enabled` as the case-insensitive words `true` or `false` (`FALSE` reads as false), `monitor.port` and `monitor.check-timeout-seconds` as integers. An entry under another prefix, such as `web.port`, is ignored and leaves the default in place.

### MONITOR-CONFIG-5 — An environment variable overrides the file value and the file overrides the default
- **kind:** req
- **depends:** MONITOR-CONFIG-4, LIFECYCLE-CONFIG-2, LIFECYCLE-CONFIG-3

The precedence, resolved by the shared `KekropConfigSource` of `kekrop-lifecycle`, is environment variable, then `kekrop.properties`, then the default. `monitor.port` is overridden by the environment variable `MONITOR_PORT`.

### MONITOR-CONFIG-6 — A non-integer port or a non-boolean enabled value throws KekropMonitorException naming the key and the value
- **kind:** req
- **depends:** MONITOR-CONFIG-4

`monitor.port` set to `not-a-number` throws `KekropMonitorException` whose message contains `port` and `not-a-number`; `monitor.enabled` set to `yes` throws one whose message contains `enabled` and `yes`. The failure is never silent and never falls back to the default.

### MONITOR-CONFIG-7 — Surrounding whitespace in a value is ignored, a non-integer check timeout throws, and the timeout reads MONITOR_CHECK_TIMEOUT_SECONDS
- **kind:** req
- **depends:** MONITOR-CONFIG-4, MONITOR-CONFIG-5, MONITOR-CONFIG-6, LIFECYCLE-CONFIG-7

A value such as `" 8082 "` is read as 8082: the loader trims surrounding whitespace before parsing. A non-integer `monitor.check-timeout-seconds` throws `KekropMonitorException` whose message names the key and the offending value, as MONITOR-CONFIG-6 does for the port. The environment variable that overrides `monitor.check-timeout-seconds` is `MONITOR_CHECK_TIMEOUT_SECONDS`, by the shared source's own mapping (LIFECYCLE-CONFIG-7).

### MONITOR-CONFIG-9 — The record only validates, the loader only parses, and the loader is static
- **kind:** info
- **depends:** MONITOR-CONFIG-4

`KekropMonitorConfig` is a value carrier: its compact constructor validates and never fills in a default; filling defaults for an omitted key is the loader's job, which trusts a value structurally only. The loader is not instantiable: every member is static. No mapping table of environment names lives in this module.

### MONITOR-CONFIG-8 — Keys use the bare module prefix, kebab-case and a unit suffix, matching web.port and database.pool-size
- **kind:** info
- **depends:** MONITOR-MODULE-3

The three keys are `monitor.enabled`, `monitor.port` and `monitor.check-timeout-seconds`: bare prefix `monitor`, kebab-case, a unit suffix (`check-timeout-seconds`). `monitor.port=0` is the documented way for a test to ask for an ephemeral port, read back through `KekropMonitorModule#boundPort()` (MONITOR-MODULE-3).
