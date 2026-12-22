### FRAMEWORK-LIFECYCLE-1 — The runtime counterpart of the handler mechanism is the module lifecycle of kekrop-lifecycle
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, ENGINE-CHAIN-2, LIFECYCLE-MODULE-1, LIFECYCLE-DISCOVERY-1, LIFECYCLE-ORDERING-3, LIFECYCLE-REGISTRY-1

Handlers act at build time; runtime modules act when the application starts. A runtime module declares itself through the `KekropModule` SPI (LIFECYCLE-MODULE-1), is discovered with `ServiceLoader` from an explicit class loader (LIFECYCLE-DISCOVERY-1), is initialized in a topological order tie-broken by name, built the same way as the handler chain (ENGINE-CHAIN-2, LIFECYCLE-ORDERING-3), and reads the application's entries from a type-keyed registry the application fills once (LIFECYCLE-REGISTRY-1). Unlike a `*-handler`, a runtime module ships into the application.
