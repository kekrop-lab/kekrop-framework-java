### REFERENCE-MODULE-1 — KekropReferenceModule has the id kekrop-reference and is discovered by the lifecycle loader
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1, LIFECYCLE-MODULE-1

`KekropReferenceModule` is a `public final` `KekropModule` with a public no-argument constructor, `id()` returns the constant `ID` (`kekrop-reference`), and it is listed in the module's `META-INF/services/org.kekrop.lifecycle.KekropModule`, so `KekropModuleLoader.load` finds it.

### REFERENCE-MODULE-2 — init forces the load: nothing is built before it, everything after it
- **kind:** req
- **depends:** REFERENCE-MODULE-1, REFERENCE-LOADING-1, LIFECYCLE-STARTUP-7

`init(KekropModuleRegistry)` triggers the one-time load of `References`; the registry argument is unused because the module reads no configuration.

### REFERENCE-MODULE-3 — init aborts startup with KekropReferenceException when the load fails
- **kind:** req
- **depends:** REFERENCE-MODULE-2, REFERENCE-FAILURE-1, LIFECYCLE-STARTUP-7

A duplicate key (or any other broken registration) is raised from `init`, so application startup aborts instead of the failure surfacing at whichever request first reads a collection.

### REFERENCE-MODULE-4 — The module declares no ordering constraint and, without the lifecycle loader, the same failure occurs at first access
- **kind:** req
- **depends:** LIFECYCLE-MODULE-2

`after()` is empty: the module reads nothing from the registry and depends on no other module having come up, so no ordering precondition exists. An application that does not use the lifecycle loader loses nothing but the earlier failure.
