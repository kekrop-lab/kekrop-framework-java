### LIFECYCLE-RUNNING-1 — KekropRunningModules is a read-only live view of the running modules, reached through the registry
- **kind:** req

A module asks "who else is running, and are they ready?" with `registry.get(KekropRunningModules.class, id())`; `kekrop-monitor` polls every other module's `ready()` this way without depending on any of them at compile time. `KekropLifecycle` layers exactly one entry of this type onto the application-built registry before the first `init`. A module that wants to keep asking after `init` returns, for example from a request-handling thread, keeps the reference (or the registry) on its own field like any other registry entry. The signature of `KekropModule#init` carries no running-modules argument.

### LIFECYCLE-RUNNING-2 — entries lists every module in the derived startup order exposing only id and ready
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1

`KekropRunningModules#entries()` returns one `Entry` per module, in the order of the list the view was built from, which `KekropLifecycle` builds from the derived startup order. `Entry#id()` is the wrapped module's `id()`.

### LIFECYCLE-RUNNING-3 — Entry.ready reads the wrapped module live and never a snapshot
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1

`Entry#ready()` calls through to the real module's `ready()` on every call, so two reads a moment apart may legitimately answer differently.

### LIFECYCLE-RUNNING-4 — The entries list is unmodifiable and an empty module list gives an empty view
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-2

`entries()` returns an unmodifiable list, and a view built over no module has no entry.

### LIFECYCLE-RUNNING-5 — Entry exposes exactly id and ready and never the wrapped module
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1

The public methods declared on `Entry` are exactly `id` and `ready` (checked by reflection), so nothing reachable from the view can call `init`, `started` or `shutdown` on another module.

### LIFECYCLE-RUNNING-6 — During init a module reaches the view through the registry it is handed
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1, LIFECYCLE-STARTUP-2

The registry passed to `KekropModule#init` by the lifecycle carries a `KekropRunningModules` entry whose entries are, in order, the modules being started.

### LIFECYCLE-RUNNING-7 — The view wraps the actual running instances and performs no readiness filtering
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1

The entries wrap the same instances the lifecycle derived the startup order from, never a fresh `ServiceLoader` rediscovery (a stateless clone would say nothing about the running instance's readiness). `entries()` lists every module whether or not its `init` or `started()` has completed at the moment of the read. A module that cares about the early-startup window encodes it in its own `ready()` (for example "not ready" until a field flips); the view does not decide that on its behalf.

### LIFECYCLE-RUNNING-8 — The view is layered onto the registry as a new registry, never a write
- **kind:** req
- **depends:** LIFECYCLE-RUNNING-1, LIFECYCLE-REGISTRY-5

The lifecycle hands each module a brand-new immutable registry holding every entry the application put plus the view; the registry the application built, and any reference to it, is never mutated. The reflection check of LIFECYCLE-REGISTRY-5 therefore still finds no `put`, `set`, `remove` or `clear` on the class.
