### LIFECYCLE-CONFIGLOG-1 — The startup log lists every declared key with its effective value and source once, before the first module init
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-LOGGING-1

`KekropConfigStartupLog` logs, through `KekropLogger` (LIFECYCLE-LOGGING-1), every declared `KekropConfigKeyDescriptor` key with its effective value and the `KekropConfigValueSource` it came from, grouped by module, and warns (never fails) about a `kekrop.properties` entry that no module declares, a likely typo. A caller who wants one key's value and source already has `KekropConfigSource#resolveWithSource`. The environment is never scanned for an "unknown" entry: the real environment holds unrelated variables no descriptor could enumerate, so an environment variable matching no descriptor is never reported.

### LIFECYCLE-CONFIGLOG-2 — One info line per declared key shows the effective value and its source
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-1, LIFECYCLE-CONFIG-5

The line is `config[<prefix>]: <key> = <value> (<source>)` with `<source>` one of `environment`, `kekrop.properties` or `default`, resolved through the same precedence `KekropConfigSource` applies: the environment value when set, else the file value, else the descriptor's default.

### LIFECYCLE-CONFIGLOG-3 — A secret key's value is masked but its source is still shown
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-2, LIFECYCLE-DESCRIPTOR-10

For a key whose descriptor has `secret` true, the value is replaced by `****` and the line never contains the real value; the source label stays.

### LIFECYCLE-CONFIGLOG-4 — Keys are grouped by module prefix and sorted by key
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-2

The lines come out sorted by full key, so keys of one module prefix are adjacent and the output is deterministic whatever the discovery order.

### LIFECYCLE-CONFIGLOG-5 — A file key declared by no descriptor produces a warning and never fails; declared keys and unrelated environment variables produce none
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-1

For each `kekrop.properties` key that no descriptor declares, in sorted order, one warning is logged: "config: unknown key '<key>' in kekrop.properties - declared by no module (typo?)." A key some descriptor declares produces no warning, and neither does an environment variable that matches no descriptor.

### LIFECYCLE-CONFIGLOG-6 — With no descriptors and no file properties nothing is logged
- **kind:** req
- **depends:** LIFECYCLE-CONFIGLOG-1

Empty descriptors and empty file properties give no info line and no warning.

### LIFECYCLE-CONFIGLOG-7 — The settings step fails the startup before the first init when the configuration is broken
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-5, LIFECYCLE-DESCRIPTOR-6, LIFECYCLE-CLASSPATH-2, LIFECYCLE-CONFIG-9, LIFECYCLE-CONFIGLOG-5

`KekropConfigStartupLog.log(classLoader)` always loads the descriptors (a malformed descriptor or a key declared twice fails, LIFECYCLE-DESCRIPTOR-5, LIFECYCLE-DESCRIPTOR-6) and reads `kekrop.properties` the way `KekropConfigSource#load` does (more than one distinct location fails, LIFECYCLE-CLASSPATH-2). Whenever at least one descriptor is declared it also builds a source per declared prefix over the already-loaded properties, which runs the environment-variable-name collision check over the whole file (LIFECYCLE-CONFIG-9), so a colliding pair fails the startup before the first `init`. With no descriptor declared no source is built here and the step does not fail on a collision; the colliding pair is refused by the first `KekropConfigSource` a module builds, and every file key is already warned about as unknown (LIFECYCLE-CONFIGLOG-5).

### LIFECYCLE-CONFIGLOG-8 — The settings log is called from start and runs before the resolved-set lines
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1

`KekropLifecycle#start` logs the settings after discovery and ordering and before the modules are initialized, so its lines come before the "Resolved ... / Startup order" lines and before the first `init`. The initialization step itself writes no settings line, which keeps it independent of the class path.
