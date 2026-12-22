### LIFECYCLE-DESCRIPTOR-1 — A module declares its config keys in a flat Properties resource at one fixed name
- **kind:** req

The resource name is `META-INF/kekrop/config-descriptor.properties`. Four suffixed properties declare one key: `web.port.type=int`, `web.port.default=8080`, `web.port.description=The HTTP port the server listens on.`, `web.port.secret=false`. A flat `Properties` file is readable with the JDK alone, and a fixed name is what lets `getResources` find every jar's contribution.

### LIFECYCLE-DESCRIPTOR-18 — The descriptor resource is present once per module jar and found through getResources, with several locations expected
- **kind:** info
- **depends:** LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-CLASSPATH-2

The resource is present once per configurable module's jar and enumerated through `ClassLoader#getResources`, the idiom `META-INF/services/...` already uses for `KekropModuleLoader`; no central registration list. Unlike `KekropConfigSource`'s single `kekrop.properties` (LIFECYCLE-CLASSPATH-2), several distinct locations are the expected case.

### LIFECYCLE-DESCRIPTOR-2 — load returns an empty list when no descriptor exists and round-trips every declared field
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1

`KekropConfigDescriptorReader.load(classLoader)` returns an empty list when no module on the classpath declares a key, and otherwise one `KekropConfigKeyDescriptor` per declared key carrying its key, type, default, description and secret flag exactly as written.

### LIFECYCLE-DESCRIPTOR-3 — Descriptors from multiple distinct locations are all discovered
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1

Keys declared by descriptors at several distinct locations (one per module jar) all appear in the result.

### LIFECYCLE-DESCRIPTOR-4 — The identical location reported twice is read once
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-3

One jar or directory on the classpath twice yields one descriptor, never a second read and never a duplicate-key refusal; `KekropConfigSource` tolerates the same case for its own single file.

### LIFECYCLE-DESCRIPTOR-5 — A malformed descriptor fails the load with a KekropLifecycleException naming the problem
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-EXCEPTION-1, LIFECYCLE-DESCRIPTOR-10

The load throws, naming the offending key or property, for: a property that ends in none of `.type`, `.default`, `.description`, `.secret`; a key missing one of the four fields; a blank `type`; a blank `description`; a `secret` value that is not exactly `true` or `false` (`yes` is refused, LIFECYCLE-DESCRIPTOR-10); and a key with no module prefix (no `.` separating a prefix, rejected by `KekropConfigKeyDescriptor` and re-thrown in this type). It throws before returning anything.

### LIFECYCLE-DESCRIPTOR-6 — The same key declared at two distinct locations is refused, naming the key and both locations
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-3

`load` throws a `KekropLifecycleException` ("Config key '<key>' is declared by more than one config descriptor: '<first>' and '<second>'.") mirroring `KekropConfigSource`'s refusal of a colliding environment variable name.

### LIFECYCLE-DESCRIPTOR-8 — The environment variable name is derived from the key and never stored in the descriptor
- **kind:** info
- **depends:** LIFECYCLE-CONFIG-7

`KekropConfigSource` maps `prefix.key` to its environment variable mechanically. A second, hand-authored copy in the descriptor could lie about which variable overrides the key, with nothing to catch the drift; every reader derives the name from `KekropConfigKeyDescriptor#key()` the way `KekropConfigSource` does.

### LIFECYCLE-DESCRIPTOR-9 — The owning module is derived from the key's prefix and never stored
- **kind:** info

The text before the key's first `.` is the module identity (`web.port` belongs to `web`). A second, independently authored "module id" field could disagree with it, so `KekropConfigStartupLog` groups by the prefix read straight off each key.

### LIFECYCLE-DESCRIPTOR-10 — The secret flag is parsed strictly because a lenient reading would expose a secret
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-5

Only the exact text `true` or `false` is accepted, never `Boolean#parseBoolean`'s "anything but true is false": a typo (`yes`, `True`, a stray space) would silently resolve to `false` and show a real secret in the startup log instead of masking it. A malformed `secret` fails the whole descriptor load.

### LIFECYCLE-DESCRIPTOR-11 — Descriptor location dedup uses the raw URL text
- **kind:** info
- **depends:** LIFECYCLE-CLASSPATH-8

Unlike `KekropConfigSource` (LIFECYCLE-CLASSPATH-8), the reader dedups by `URL#toExternalForm()`: it expects many legitimate locations, and the same jar reported under two differently-cased classpath entries can therefore surface as a spurious "duplicate key" refusal.

### LIFECYCLE-DESCRIPTOR-12 — A duplicate key across distinct locations refuses whether or not the declarations agree
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-6

There is no leniency for "identical content, so probably the same module counted twice": the same key declared by two modules is always a fail-fast refusal.

### LIFECYCLE-DESCRIPTOR-15 — KekropConfigKeyDescriptor rejects a blank key, type or description and a key with no module prefix
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1

The record's compact constructor throws an `IllegalArgumentException` for a blank `key`, a blank `type`, a blank `description`, and a `key` with no `.` or with nothing before its first `.` (`prefix.key` is required).

### LIFECYCLE-DESCRIPTOR-16 — KekropConfigKeyDescriptor keeps every field as given and a blank default is legitimate
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-15

`key`, `type`, `defaultValue`, `description` and `secret` are returned exactly as passed. An empty default is a legitimate default (an unset optional value).

### LIFECYCLE-DESCRIPTOR-17 — Descriptor errors carry the location and the descriptor type is informational
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-5, LIFECYCLE-DESCRIPTOR-15

A malformed descriptor reads "Malformed config descriptor '<location>': <reason>", and an unreadable one "Failed to read config descriptor '<location>'." with the `IOException` as cause. A key ending in its first `.` (nothing after it) is rejected like one with no prefix. Its `type` is a one-word name, informational only: never parsed or validated against a fixed vocabulary by this module.
