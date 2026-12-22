### MAVEN-PLUGIN-RELEASE-1 — The seal-schema-changes goal is an explicit goal that runs every handler-contributed release action
- **kind:** info
- **depends:** FRAMEWORK-RELEASE-2, FRAMEWORK-RELEASE-1, ENGINE-RELEASE-1, ENGINE-RELEASE-5

Goal `seal-schema-changes` (`KekropSealSchemaChangesMojo`): `@Mojo(requiresDependencyResolution = COMPILE, threadSafe = true)` with no `defaultPhase`, run once by name, `mvn kekrop:seal-schema-changes`, in a consumer's own release step after the version is set to a non-`SNAPSHOT` value and before the release commit. `COMPILE` populates `project.getArtifacts()` for the descriptor scan, as for `generate`.
It asks `HandlerLayerBuilder` for the resolved handler layer, loads the actions with `ReleaseActionLoader.load` and calls `run(context)` on each in discovery order, closing the layer afterwards. The `ReleaseAction` contract and the engine-side loader are FRAMEWORK-RELEASE-1.

### MAVEN-PLUGIN-RELEASE-2 — A plain lifecycle build never runs seal-schema-changes and never rewrites the source tree
- **kind:** req
- **depends:** MAVEN-PLUGIN-RELEASE-1

The goal has no lifecycle binding because a build must not rewrite the source tree. An ordinary `mvn verify` over a project that carries a discoverable release action and a pending change set succeeds and leaves the source tree as it was: nothing sealed, and the pending file neither emptied nor rewritten.

### MAVEN-PLUGIN-RELEASE-3 — Zero discovered release actions is not a failure and writes nothing
- **kind:** req
- **depends:** MAVEN-PLUGIN-RELEASE-1

Invoked in a project that declares no dependency at all, the goal succeeds, finds no `ReleaseAction` on the empty handler layer, and creates no `*.yaml` file under the project and no build-artifact directory under `target/kekrop`.

### MAVEN-PLUGIN-RELEASE-4 — A release action contributed by a handler is discovered through the light dependency and run
- **kind:** req
- **depends:** MAVEN-PLUGIN-RELEASE-1, MAVEN-PLUGIN-DISCOVERY-15, DATABASE-HANDLER-SEAL-1

A project declaring only the light `kekrop-database` has `kekrop-database-handler` auto-resolved off its descriptor, whose contributed action (DATABASE-HANDLER-SEAL-1) is discovered and run by `kekrop:seal-schema-changes` after `process-classes` produced the current-model artifact. The real feature end to end seals the pending change set into the versioned file for its database, and the pending file still exists afterwards, emptied and not deleted.

### MAVEN-PLUGIN-RELEASE-5 — The context carries the project base dir, the main resources dir and the version exactly as Maven resolves it
- **kind:** info
- **depends:** MAVEN-PLUGIN-RELEASE-1

The goal builds the `ReleaseActionContext` itself, not the action: `${project.basedir}`, `${project.basedir}/src/main/resources` (the standard layout) and `${project.version}` including a `-SNAPSHOT` suffix when present. Refusing a snapshot is each contributed action's own call; the goal has no opinion on what is releasable. All three parameters are read-only.

### MAVEN-PLUGIN-RELEASE-6 — Failures of the goal are wrapped into MojoExecutionException, an action's own refusal included
- **kind:** info
- **depends:** MAVEN-PLUGIN-RELEASE-1

`HandlerDescriptorException` becomes the same `Kekrop found an invalid handler descriptor on the project's dependencies: ...` as for `generate`; `IOException` becomes `Kekrop could not build or close the handler class loader`; any `RuntimeException` becomes `Kekrop release action failed: <message>`. The last wraps an action's refusal (an existing target release file, a `-SNAPSHOT` version, a red forgotten-entry check) from a module this Mojo does not depend on, because `ReleaseAction#run` declares no checked exception, mirroring `Handler#handle`.

### MAVEN-PLUGIN-RELEASE-7 — The plugin stays feature-agnostic and all database logic lives in the contributed action
- **kind:** info
- **depends:** MAVEN-PLUGIN-RELEASE-1, FRAMEWORK-RELEASE-1

The goal carries no database or other feature logic and no compile dependency, in either direction, on `kekrop-database-handler` or any feature module; actions are discovered like handlers (plugin dependencies and `ServiceLoader`, never the user project's classpath). The extension-point interface lives in `kekrop-engine` beside `Handler` and `Context`, where every handler-facing contract lives: this module discovers and runs contributed actions, it does not define the contract. The sealing logic is the `kekrop-database-handler` module's own.
