### LIFECYCLE-CONFIG-1 — KekropConfigSource resolves a key from the environment, then kekrop.properties, then the caller's default, never a third source
- **kind:** info

`KekropConfigSource` is the config source every module's own loader reads through: one shared `kekrop.properties` classpath file (its name is the public constant `RESOURCE_NAME`, `kekrop.properties`), per-module `prefix` scoping and a mandatory environment-variable override. Java system properties (`-D...`) are not a source: they duplicate the environment variable in different syntax, and a third source is one more rule for someone to forget. The file carries every module's settings together under a `prefix.key` convention (`web.port`, `database.url`), easier to substitute wholesale in a container than a file per module.

### LIFECYCLE-CONFIG-2 — An environment variable overrides the file entry
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

When both the mapped environment variable and the `prefix.key` file entry exist, `get(key)` returns the environment value.

### LIFECYCLE-CONFIG-3 — The file entry is used when no environment variable overrides it
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

With no mapped environment variable, `get(key)` returns the `prefix.key` file entry.

### LIFECYCLE-CONFIG-4 — get with a default falls back to the caller's own default when neither source supplies a value
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

`get(key, defaultValue)` returns the caller's compiled-in default as the third and last step of the precedence. `get(key)` is `Optional` and is empty when neither source supplies a value.

### LIFECYCLE-CONFIG-5 — resolveWithSource reports which precedence step supplied the value
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

`resolveWithSource(key, defaultValue)` returns a `Resolved(value, source)` whose `source` is `KekropConfigValueSource.ENVIRONMENT` when the environment supplied the value, `FILE` when only the file did, and `DEFAULT` (with `defaultValue` as the value) when neither did. `get` resolves with the same precedence.

### LIFECYCLE-CONFIG-6 — Two prefixes never collide on the same file key suffix
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

A source reads only the keys under the `prefix` it was built with, so two modules over one shared file resolve `web.timeout` and `database.timeout` independently: each `get("timeout")` returns the value of its own `prefix.key`.

### LIFECYCLE-CONFIG-7 — prefix.key maps to its environment variable name by replacing dots and hyphens with underscores and upper-casing
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-18, MAVEN-PLUGIN-CONFIG-5

`database.password` maps to `DATABASE_PASSWORD` and `database.pool-size` to `DATABASE_POOL_SIZE`. The mapping is mechanical and not configurable.

### LIFECYCLE-CONFIG-8 — The underscore name overrides a hyphenated file key and the hyphenated variable name is never consulted
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-7

With a file key `database.pool-size`, the variable `DATABASE_POOL_SIZE` overrides it, and a variable spelled `DATABASE_POOL-SIZE` is ignored: there is no fallback to the hyphenated name.

### LIFECYCLE-CONFIG-9 — Two file keys mapping to the same environment variable name are refused, anywhere in the file
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-7

Building a source over file properties with two keys that map to one variable name throws a `KekropLifecycleException` whose message names both keys and the variable (`a-b.c` and `a.b.c` both map to `A_B_C`). The whole file is checked, not only the keys under the source's own prefix: a cross-prefix pair collides as readily as a same-prefix one.

### LIFECYCLE-CONFIG-11 — A built source snapshots both the environment map and the file properties
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

Mutating the caller's environment `Map` or file `Properties` after the source is built never changes what it resolves.

### LIFECYCLE-CONFIG-13 — load with an explicit environment resolves overrides against that map, not the process environment
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-15

`load(classLoader, prefix, environment)` overrides the classpath file's entries from the supplied map, including an empty map (no override), and logs the override count computed against that map and not against the real environment.

### LIFECYCLE-CONFIG-15 — The environment is a visible input of load
- **kind:** info

`load` takes the environment as an explicit input; the shorter forms are the common-case convenience and use `System.getenv()`, so every call site keeps resolving against the real environment.

### LIFECYCLE-CONFIG-18 — Name mapping is mechanical and the environment override exists because of secrets
- **kind:** info
- **depends:** LIFECYCLE-CONFIG-1

The `kekrop.properties` file lives in the repository, and a production password cannot, because git remembers forever; it is absent from the file and supplied from the environment at deploy time. That is why the override is mandatory rather than a convenience, and why the mapping is not configurable: nothing could then disagree about which variable overrides a key.

### LIFECYCLE-CONFIG-19 — The config source never creates, resolves or injects anything and the fallback decision belongs to the consuming module
- **kind:** info
- **depends:** LIFECYCLE-CONFIG-1, LIFECYCLE-REGISTRY-8

It is a read-only view over an already-loaded `Properties` file and the process environment, returning `String`; a caller wanting an `int` or `boolean` parses it itself. The decision "if the registry carries no entry for my config type, load my own via `KekropConfigSource`" lives in each consuming module (a `KekropWebConfigLoader` at prefix `web`, a `KekropDatabaseModule` fallback at prefix `database`); this module supplies only the shared mechanism.

### LIFECYCLE-CONFIG-22 — A source over already-loaded properties resolves with the same precedence as load
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

Building a source over already-loaded file properties resolves the environment first, then the file properties, then the caller's default, exactly as `load` does. The startup log relies on it to build one source per declared prefix from a single classpath read, instead of re-reading the file and re-emitting `load`'s per-prefix line once per module before that module's own `init`.

### LIFECYCLE-CONFIG-23 — The collision check applies to every way a source is built
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-9

The environment-variable-name collision check runs before anything else in the one constructor every entry point ends in, so the rule applies identically to a real classpath file and to a source built over loaded properties.
