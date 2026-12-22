### LIFECYCLE-REGISTRY-1 — The application fills a type-keyed registry once and every module reads it, never the reverse
- **kind:** info

`KekropModuleRegistry` is the "box" of the module lifecycle. The application builds it with `KekropModuleRegistry.builder()`, `put`s a type-keyed entry for each value the run needs and `build()`s it; the built registry is handed to every `KekropModule#init`. The direction is application to module only. The registry is expected to carry configuration (connection settings, a signing secret, timeouts), not live services: a framework module builds its own live objects from the configuration it reads. The one recorded exception is a ready-made `DataSource`, handed over the same way.

### LIFECYCLE-REGISTRY-2 — get returns the entry the application put for the requested type
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-1

`get` returns the very instance put under that type, typed as the requested type, so a handed-back value always matches the type it was requested under.

### LIFECYCLE-REGISTRY-3 — A second put for the same type overwrites the first
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-1

`Builder#put` with a type already put replaces the earlier entry; the built registry holds only the last value for that type.

### LIFECYCLE-REGISTRY-4 — get for a type nobody put fails fast, naming both the type and the asking module
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-2

`get(type, requestedBy)` throws `KekropMissingRegistryEntryException` whose message contains both the type's class name and `requestedBy` (normally the module's own `id()`), never a bare "not found" that a reader must trace back to its caller by hand.

### LIFECYCLE-REGISTRY-5 — The built registry declares no write path and is not its own builder
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-1

Read-only for a module is structural, not a convention a module is trusted to honor. Only `KekropModuleRegistry.Builder` declares `put`; the built `KekropModuleRegistry` has no `put`, `set`, `remove` or `clear` method (checked by reflection over its declared methods), and `Builder` and `KekropModuleRegistry` are two distinct types with no path from one back to the other.

### LIFECYCLE-REGISTRY-6 — build snapshots the builder so a later put never leaks into a built registry
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-5

`Builder#build()` copies the accumulated entries into an immutable `Map.copyOf`; a `put` on the builder after `build()` does not change the registry already built.

### LIFECYCLE-REGISTRY-7 — tryGet returns the entry or an empty Optional, takes no requestedBy and never throws the missing-entry exception
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-1

`tryGet(Class<T>)` is the explicit optional read for a module to which absence is a legitimate configuration: it returns `Optional.of(entry)` when the application put one and `Optional.empty()` otherwise. It has no `requestedBy` parameter, because that parameter exists on `get` solely to address a missing-entry failure and `tryGet` never throws `KekropMissingRegistryEntryException`. There is no `boolean has(Class)`: a caller's real need is the value, and a presence test would force a second call to fetch it.

### LIFECYCLE-REGISTRY-8 — The registry never creates, scans, resolves or injects anything
- **kind:** info
- **depends:** LIFECYCLE-REGISTRY-1

It is a map from a type to an object the application already made: it constructs no value, discovers no type by classpath scanning and picks no implementation on a module's behalf. The drift from here into a home-grown dependency-injection container is short and one-way, so such a step must not be added.
