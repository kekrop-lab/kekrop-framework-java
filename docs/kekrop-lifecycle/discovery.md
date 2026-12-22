### LIFECYCLE-DISCOVERY-1 — KekropModuleLoader discovers modules through ServiceLoader from the class loader it is given
- **kind:** req
- **depends:** ENGINE-DISCOVERY-1, ENGINE-RELEASE-5

`KekropModuleLoader.load(classLoader)` returns every `KekropModule` registered under `META-INF/services/org.kekrop.lifecycle.KekropModule` on that loader's classpath. It is implemented the same way as the engine's `HandlerLoader` (ENGINE-DISCOVERY-1) and `ReleaseActionLoader` (ENGINE-RELEASE-5), and nothing else registers a module: no allow-list and no central file listing every participant.

### LIFECYCLE-DISCOVERY-2 — A provider that cannot be loaded fails discovery at once as a KekropLifecycleException keeping the ServiceConfigurationError as cause
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1, ENGINE-DISCOVERY-2

`load` iterates the `ServiceLoader` eagerly, so every provider is constructed during the call. A `ServiceConfigurationError` from a broken registration is wrapped in a `KekropLifecycleException` with the error as its cause, instead of surfacing lazily and far from the registration.

### LIFECYCLE-DISCOVERY-3 — Discovery uses exactly the class loader it is given and never the ambient context loader
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1

The class loader is an explicit argument of discovery: the set found is the set registered on that loader, and the ambient context loader is never used implicitly by `load`.

### LIFECYCLE-DISCOVERY-4 — ServiceLoader order is never relied on
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1, ENGINE-DISCOVERY-1, LIFECYCLE-ORDERING-1, LIFECYCLE-ORDERING-3

The returned list is "all discovered modules", not "ordered modules", and may be empty when none is registered; callers must not depend on its order. Deriving a deterministic order and rejecting a module class discovered twice is `KekropModuleChain`'s job (LIFECYCLE-ORDERING-1, LIFECYCLE-ORDERING-3), implemented the same way as ENGINE-DISCOVERY-1 for handlers.
