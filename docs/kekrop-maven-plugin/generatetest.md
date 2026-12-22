### MAVEN-PLUGIN-GENERATETEST-1 — The generate-test goal runs the generate pipeline over target/test-classes so test-declared triggers are woven
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATE-2

The trigger annotations of the boxed web feature (`@StatusCode`, `@ErrorCode`, `@Intercepts` and the route annotations) are `RetentionPolicy.CLASS`, so they take effect only in the dispatcher `kekrop-web-handler` generates at build time. `generate` weaves only `${project.build.outputDirectory}`, so a trigger declared under `src/test/java` would never be woven, and a consumer could not test its REST error contract in-process without shipping a production route.
Goal `generate-test` (`KekropGenerateTestMojo`): `defaultPhase = PROCESS_TEST_CLASSES`, `requiresDependencyResolution = TEST`, `threadSafe = true`. It runs the identical `KekropGenerationPipeline` over `${project.build.testOutputDirectory}` and `MavenProject#getTestClasspathElements()`. It is enabled by an `<execution>` naming the goal; the plugin `<dependencies>` that serve `generate` serve it too, since both share one plugin realm.

### MAVEN-PLUGIN-GENERATETEST-2 — generate-test weaves target/test-classes only, leaves the main jar untouched and is idempotent
- **kind:** req
- **depends:** MAVEN-PLUGIN-GENERATETEST-1

After the full lifecycle (`package`, run twice with no `clean`): a main-source trigger class is woven by `generate` in `target/classes`, a test-source trigger class is woven into `target/test-classes` and never into `target/classes`, each carrying the rewrite exactly once and passing `ClassFile.verify`. The packaged main jar holds the main class but neither the woven test class nor any `META-INF/services` entry.

### MAVEN-PLUGIN-GENERATETEST-3 — generate-test keeps its own pristine state, never shared with generate
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATETEST-1, MAVEN-PLUGIN-PRISTINE-3

The idempotent-re-run state lives at `target/kekrop/pristine-test` and `target/kekrop/pristine-test-index.properties`, distinct from `generate`'s `target/kekrop/pristine` and `pristine-index.properties`. The goals weave different, independently re-runnable folders; a shared index would let one goal's restore and record step observe and prune the other's rewritten classes, corrupting both.

### MAVEN-PLUGIN-GENERATETEST-4 — The test classpath is a superset of the compile classpath and widens handler discovery and reuses the scanned SPIs
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATETEST-1, MAVEN-PLUGIN-REGISTRAR-10

`getTestClasspathElements()` already includes `target/classes`, so test code resolves main types. `HandlerLayerBuilder` reads `project.getArtifacts()`, whose contents follow the `ResolutionScope` the calling Mojo declares, so a handler declared at test scope (impossible for `generate`) is discovered too with no change to `HandlerLayerBuilder`. `KekropMojo.SCANNED_SPIS` is reused unchanged, so a test-declared controller or entity is found through `ServiceLoader` like a production one; the services files are written into `target/test-classes/META-INF/services/`.

### MAVEN-PLUGIN-GENERATETEST-5 — The main output directory is unreachable from this goal by construction
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATETEST-2

`generate-test` never reads, restores, snapshots or writes anything under `${project.build.outputDirectory}`: every step of `KekropGenerationPipeline.run` is parameterized on the same `classesDir` within one call, and `KekropGenerateTestMojo` always passes `testOutputDirectory`. A jar built from `target/classes` alone (ordinary `jar:jar` behaviour) therefore carries nothing this goal wove and no service file it wrote.

### MAVEN-PLUGIN-GENERATETEST-6 — maven.test.skip skips the goal and an absent test output directory is a no-op
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATETEST-1

The `skip` parameter is bound to the user property `maven.test.skip` (default `false`), the convention `maven-surefire-plugin` honours; when set, the goal logs an info line and returns. When `testOutputDirectory` is not a directory (no test sources compiled yet) it logs an info line and returns instead of failing: `KekropEngine`'s `collectClassFiles` (`Files.walk`) throws an `EngineException` wrapping a `NoSuchFileException` on a non-existent directory, so the Mojo checks `Files.isDirectory` itself before the pipeline. An existing but empty directory is not special-cased and goes through the pipeline.

### MAVEN-PLUGIN-GENERATETEST-7 — A test route sharing a production route's path and verb fails server start in tests, not a build step
- **kind:** info
- **depends:** MAVEN-PLUGIN-GENERATETEST-4, WEB-HANDLER-ROUTETABLE-3

`generate` and `generate-test` each weave and validate their own class folder, so the duplicate path-and-verb check (WEB-HANDLER-ROUTETABLE-3) sees one of the two folders per pass. At test run time `KekropWeb.prepare()` aggregates every `KekropWebRouteRegistrar` that `ServiceLoader` finds on the test classpath, which carries both `target/classes`'s and `target/test-classes`'s registrar, into one table, and its duplicate check fires then. This is the fixture's naming collision to avoid, not a defect in either goal: give test-only fixtures a distinct path prefix.
