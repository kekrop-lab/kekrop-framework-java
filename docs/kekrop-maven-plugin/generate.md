### MAVEN-PLUGIN-GENERATE-1 — The generate goal is declared on KekropMojo, bound to process-classes with compile resolution
- **kind:** info
- **depends:** FRAMEWORK-FLOW-2

Goal `generate` (`KekropMojo`): `defaultPhase = PROCESS_CLASSES`, `requiresDependencyResolution = COMPILE`, `threadSafe = true` (the engine is stateless across runs and the Mojo holds no mutable shared state). Read-only parameters, derived from the project and never set by the user: `outputDirectory` (`${project.build.outputDirectory}`, the compiled-output folder the engine reads and writes back into), `buildDirectory` (`${project.build.directory}`, the root of the pristine state, always outside `outputDirectory`), the `project` and the resolver session. `RepositorySystem` is injected with `@Inject`.

### MAVEN-PLUGIN-GENERATE-2 — One generation pass restores, resolves the handler layer, runs the engine, records, then writes the services files
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATE-1, MAVEN-PLUGIN-PRISTINE-2, ENGINE-RUN-1, ENGINE-RUN-10, MAVEN-PLUGIN-UNPROCESSED-1, MAVEN-PLUGIN-UNPROCESSED-6

`KekropGenerationPipeline.run` is the one place the sequence lives, preceded in `generate` by the dependency check (MAVEN-PLUGIN-UNPROCESSED-6) and closed by the marker (MAVEN-PLUGIN-UNPROCESSED-1): (0) `PristineStore.beforeGenerate` (restore and snapshot, MAVEN-PLUGIN-PRISTINE-2); (1) the classpath elements become URLs; (2) `HandlerLayerBuilder.build` composes the handler layer and a leaf `URLClassLoader` over the classpath is parented on it; `KekropEngine.run` on `new EngineInput(classesDir, loader, listener)`, the listener calling `PristineStore.beforeWrite` to record each rewrite ahead of the write (MAVEN-PLUGIN-PRISTINE-2); (3) `PristineStore.afterGenerate` (record and prune), only after the engine succeeded; (4) `RegistrarServiceFileWriter.write` over `KekropMojo.SCANNED_SPIS`, after the engine run: an ungenerated registrar cannot be found.
The leaf carries the project classpath so the resolvers see the project's types without codegen reaching the app classpath.

### MAVEN-PLUGIN-GENERATE-3 — Handlers wired by hand in the plugin dependencies still weave the project, the documented two-dependency fallback
- **kind:** req
- **depends:** MAVEN-PLUGIN-GENERATE-2, FRAMEWORK-DISCOVERY-4

With the light lib as the project compile dependency and the handler listed in the plugin `<dependencies>`, `generate` rewrites the trigger-annotated class: the marker method appears, the opaque original body survives, and the class passes `ClassFile.verify`. This manual wiring stays supported beside auto-resolution.

### MAVEN-PLUGIN-GENERATE-4 — Both created class loaders are closed when the pass ends
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATE-2

The handler layer and the leaf loader are opened in one try-with-resources, so they close at the end of the run and no build-time codegen lingers; resources close in reverse order, so the leaf closes before the handler layer. A failure while building or closing either loader surfaces as an `IOException`.

### MAVEN-PLUGIN-GENERATE-5 — Each failure of a generation pass maps to a MojoExecutionException with a fixed message
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATE-2, MAVEN-PLUGIN-DISCOVERY-16, MAVEN-PLUGIN-DISCOVERY-12, MAVEN-PLUGIN-UNPROCESSED-5

`PristineStoreException` becomes `Kekrop's idempotent-re-run state under '<target/kekrop>' is corrupted: ...`; `HandlerDescriptorException` becomes `Kekrop found an invalid handler descriptor on the project's dependencies: ...` (MAVEN-PLUGIN-DISCOVERY-16); `DependencyResolutionRequiredException` becomes `Kekrop could not resolve the project's compile classpath` (the test classpath for `generate-test`); `EngineException` becomes `Kekrop code generation failed`; `IOException` becomes `Kekrop could not build or close the class loaders, could not read/write its idempotent-re-run state under target/kekrop, or could not scan for/write a registrar services file`. An unresolvable handler GAV is a `MojoExecutionException` already (MAVEN-PLUGIN-DISCOVERY-12). The two goals share these messages; the dependency check of `generate` has its own (MAVEN-PLUGIN-UNPROCESSED-5).

### MAVEN-PLUGIN-GENERATE-7 — Classpath elements become URLs through file, URI, URL and the helper returns a fully populated array
- **kind:** info
- **depends:** MAVEN-PLUGIN-QDOX-1, MAVEN-PLUGIN-CONFIG-13

`toUrls` converts each classpath element with `new File(path).toURI().toURL()`, the non-deprecated path that escapes spaces and special characters. The returned array is never `null` and never holds a `null` element; the array return type is deliberately unannotated (MAVEN-PLUGIN-QDOX-1) and the `@return` tag is the contract. A path that cannot become a URL is an `IOException` (`MalformedURLException`). `KekropConfigExampleMojo` carries its own copy of the seven-line helper on purpose (MAVEN-PLUGIN-CONFIG-13).

### MAVEN-PLUGIN-GENERATE-8 — An absent compiled output directory is a no-op for the generate goal
- **kind:** req
- **depends:** MAVEN-PLUGIN-GENERATETEST-6, MAVEN-PLUGIN-UNPROCESSED-6

When the project's compiled output directory (`${project.build.outputDirectory}`) does not exist, for example an application with no sources of its own that only depends on framework modules, `generate` logs one info line naming the directory and saying there is nothing to weave, and succeeds unless the dependency check fails (MAVEN-PLUGIN-UNPROCESSED-6). It returns before the pipeline: no engine run, no SPI scan, no pristine or index write. The Mojo checks `Files.isDirectory` itself because the engine fails on a non-existent directory handed to it. This is the same shape as `generate-test` (MAVEN-PLUGIN-GENERATETEST-6). An existing but empty directory is not special-cased and goes through the pipeline.
