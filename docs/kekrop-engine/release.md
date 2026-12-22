### ENGINE-RELEASE-1 — The release-action extension point lives in the engine beside Handler and Context
- **kind:** info
- **depends:** FRAMEWORK-RELEASE-1, MAVEN-PLUGIN-RELEASE-1

`ReleaseAction`, `ReleaseActionContext` and `ReleaseActionLoader` are a feature-agnostic SPI. `kekrop-maven-plugin`'s `seal-schema-changes` goal discovers contributed actions through `ServiceLoader` over the plugin's own dependencies, via `ReleaseActionLoader.load(ClassLoader)` (MAVEN-PLUGIN-RELEASE-1), so the interface belongs where every other handler-facing contract already lives. The engine has no opinion on what an action does, exactly as for a `Handler`; an action never runs inside `KekropEngine.run(EngineInput)` and never receives a `Context`. `kekrop-database-handler` contributes the one action, `SchemaChangesSealAction`, and the plugin stays feature-agnostic, merely running every discovered action (FRAMEWORK-RELEASE-1).

### ENGINE-RELEASE-2 — ReleaseAction.run performs one action and a refusal is a throw with nothing written
- **kind:** info
- **depends:** ENGINE-RELEASE-1, FRAMEWORK-RELEASE-2

A refusal (an invalid precondition, such as a target artifact already present or an unreleasable version) is signalled by throwing, and an implementation must not have written anything durable before it throws, so a refused action leaves the tree as it found it.

### ENGINE-RELEASE-3 — ReleaseActionContext carries the project base directory, resources directory and version
- **kind:** req
- **depends:** ENGINE-RELEASE-1

The context carries exactly the project base directory, the resources directory and the project version, verbatim.

### ENGINE-RELEASE-4 — The context is deliberately minimal and points at the source tree
- **kind:** info
- **depends:** ENGINE-RELEASE-3

It is not a build directory or a compiled-classes folder: a release action runs at a consumer's own release step, never bound to a lifecycle phase, and reads and writes the source tree (`resourcesDir`) by design, since a build must never rewrite the source tree. `projectVersion` is exactly as Maven resolves it, a `-SNAPSHOT` suffix included, and a concrete action decides whether that is a refusal. An action needing prior build output derives that path itself from `projectBaseDir` under the standard `target/` convention.

### ENGINE-RELEASE-5 — ReleaseActionLoader discovers actions through ServiceLoader from a given class loader
- **kind:** req
- **depends:** ENGINE-RELEASE-1, ENGINE-DISCOVERY-1, ENGINE-DISCOVERY-2, LIFECYCLE-DISCOVERY-1

Every `ReleaseAction` registered for the given class loader is returned (the caller's own goal writes nothing when there is none); a provider that cannot be loaded or instantiated makes discovery throw `EngineException` that keeps the `ServiceConfigurationError` as its cause. It is implemented the same way as the handler loader (ENGINE-DISCOVERY-1, ENGINE-DISCOVERY-2) and the module loader (LIFECYCLE-DISCOVERY-1).
