### ENGINE-DISCOVERY-1 — HandlerLoader discovers handlers through ServiceLoader from the class loader it is given
- **kind:** req

`HandlerLoader.load(classLoader)` returns every `Handler` registered for that loader (an empty list when none is). The list carries no ordering guarantee: callers must not depend on its order, because ordering and the duplicate-`handles()` check belong to `HandlerChain`.

### ENGINE-DISCOVERY-2 — Handler discovery is materialized eagerly so a broken registration fails at discovery
- **kind:** req
- **depends:** ENGINE-DISCOVERY-1

`ServiceLoader` creates providers lazily during iteration, so `HandlerLoader.load` iterates it fully. A provider that cannot be loaded or instantiated makes it throw `EngineException` ("handler discovery via ServiceLoader failed") that keeps the `ServiceConfigurationError` as its cause.

### ENGINE-DISCOVERY-3 — The class loader is an explicit argument and a null loader is rejected
- **kind:** req
- **depends:** ENGINE-DISCOVERY-1

A null class loader is rejected instead of being handed to `ServiceLoader`, because `ServiceLoader.load(service, null)` would silently fall back to the system class loader and discover the wrong set.

### ENGINE-DISCOVERY-4 — Handlers must be discovered from the plugin's own class realm, never from user code
- **kind:** info
- **depends:** ENGINE-DISCOVERY-3, FRAMEWORK-DISCOVERY-4, FRAMEWORK-DISCOVERY-5

In production the loader is the Maven plugin's class realm, so handlers are found in the plugin's own dependencies and its handler layer and never leak from or into the user application's runtime classpath.
