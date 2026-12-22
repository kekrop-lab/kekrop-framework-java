### ENGINE-RUNSTATE-1 — Context gives a handler a run-scoped object keyed by a class token, created on first use
- **kind:** req

`Context` offers one method that returns an object scoped to the current engine run and keyed by a class token. The first call for a key creates the object through a caller-supplied factory; every later call with the same key in the same run returns that same instance and does not call the factory again. All parameters and the return are `@NotNull`. The store is single-threaded, matching the engine's threading model (handlers run sequentially on one thread): it is not synchronized and not safe for concurrent use.

### ENGINE-RUNSTATE-2 — The run-scoped object is the same instance for every handler and from runComplete
- **kind:** req
- **depends:** ENGINE-RUNSTATE-1, ENGINE-RUNCOMPLETE-3

Within one engine run the same key yields the same instance in every handler of the run, in every `handle(Context)` call, and in `Handler#runComplete(Context)`. State a handler puts in it during the per-class pass is therefore visible to `runComplete`.

### ENGINE-RUNSTATE-3 — Each run starts with empty run-scoped state and nothing survives into another run
- **kind:** req
- **depends:** ENGINE-RUNSTATE-1

A new engine run starts with no run-scoped object: the first call for a key in a second run creates a fresh instance through the factory, never the first run's. The engine holds this state per run, not in static state.

### ENGINE-RUNSTATE-4 — A factory that returns null fails fast with an EngineException naming the key
- **kind:** req
- **depends:** ENGINE-RUNSTATE-1

When the factory returns `null` for a key, the call throws `EngineException` whose message names the key, and no object is stored for that key.

### ENGINE-RUNSTATE-5 — Keys are class tokens, so handler families collide only by sharing a key class
- **kind:** req
- **depends:** ENGINE-RUNSTATE-1

Two different key classes address two independent objects in the same run; two callers get the same object only when they pass the same key class. Unrelated handler families that use their own key classes therefore cannot see each other's state.

### ENGINE-RUNSTATE-6 — The run-scoped state method is a default that throws; only the engine's run context provides real state
- **kind:** req
- **depends:** ENGINE-RUNSTATE-1, ENGINE-SPI-3

The run-scoped state method is a `default` method of `Context` (ENGINE-SPI-3), and its default throws `UnsupportedOperationException` whose message names the implementing class. Only the engine's own run context, `ClassWorld`, overrides it and provides real run-scoped state. Every other `Context` implementation, test doubles included, inherits the throwing default and needs no change, so a handler run on a foreign `Context` fails loud instead of silently losing run scope. No existing method signature, return type or thrown-exception set changes.

### ENGINE-RUNSTATE-8 — A run-state factory must not request the run-scoped object of its own key
- **kind:** info
- **depends:** ENGINE-RUNSTATE-1

Known limitation: a factory that calls the run-scoped state method for the key it is creating finds no stored object yet, so the nested call creates a second instance; the outer call then stores its own and the last write wins, leaving two instances for one key. The factory must not ask for its own key.

### ENGINE-RUNSTATE-9 — A run-scoped key must be a reference-type class token
- **kind:** info
- **depends:** ENGINE-RUNSTATE-1

Known limitation: with a primitive class token (for example `int.class`) as the key, the first call creates and returns the object but the second call fails with a `ClassCastException`, because the stored object cannot be cast to the primitive type. The key must be a reference type.
