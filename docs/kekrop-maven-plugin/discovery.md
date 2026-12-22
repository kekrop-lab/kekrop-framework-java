### MAVEN-PLUGIN-DISCOVERY-2 — A Handler service file on the user's own compile classpath would still be discovered
- **kind:** info
- **depends:** ENGINE-DISCOVERY-1

Known limitation: `ServiceLoader` aggregates service files from the parent and from the child loader's own URLs, so a `Handler` service file on the project compile classpath would be found too. The literal wording "handler discovery never from the user project's classpath" is therefore not enforced by the loader wiring.
The invariant's purpose, that codegen never leaks into the application runtime, holds: the handler artifacts are build-time only (`provided` in the plugin, never shipped), and in the normal wiring no `Handler` service file is on the project classpath (handlers compile against `kekrop-engine`, which is not a user-app dependency; the shipped `kekrop-<feature>` libs carry the annotation and runtime, not the handler). A user putting a `Handler` on their own compile classpath is an explicit act, not a framework leak.

### MAVEN-PLUGIN-DISCOVERY-4 — A feature's light artifact names its handler in META-INF/kekrop/handler.properties with a build-stamped version
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6, FRAMEWORK-DISCOVERY-7

The descriptor holds exactly one key, `handler = groupId:artifactId:version`, the coordinates of the matching build-time `kekrop-<feature>-handler`. `groupId:artifactId` are fixed literals; the version segment is `${project.version}` in the source resource, interpolated by Maven resource filtering from the feature module's own version, never hand-typed (a hand-typed version lets the annotation and its generator drift apart).
The link is a properties file, not a Maven `<dependency>`: there is no build-graph edge from the light artifact to the heavy handler, so the build-time-only artifact cannot leak into the application runtime through it (FRAMEWORK-DISCOVERY-7).

### MAVEN-PLUGIN-DISCOVERY-5 — A handler GAV is exactly three non-blank colon-separated segments, each stripped
- **kind:** req

A handler descriptor value yields typed coordinates for exactly three non-blank `:`-separated segments, each stripped of surrounding whitespace. Any other shape throws `HandlerDescriptorException`: too few or too many segments, an empty segment (trailing included, so `a:b:` and `a::c` are rejected, not trimmed), or a whitespace-only segment.

### MAVEN-PLUGIN-DISCOVERY-7 — The scanner collects the coordinates of every jar with a valid descriptor and skips jars without one
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-5

`HandlerDescriptorScanner.scan(jars)` opens each jar and reads `META-INF/kekrop/handler.properties`; the `handler` key is parsed with `HandlerCoordinates.parse` (after `trim`). A jar without the descriptor entry is skipped silently, as every non-kekrop dependency is. An empty input yields an empty list.

### MAVEN-PLUGIN-DISCOVERY-8 — A present but invalid descriptor, or an unreadable archive, fails the scan with HandlerDescriptorException naming the jar
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-7

`scan` throws `HandlerDescriptorException` when a jar carries the descriptor but no `handler` key, or a `handler` value that is not three non-blank segments (the message names the jar and the descriptor path), and when a file cannot be opened as an archive (the message names the jar). A broken feature contract stops the build rather than silently dropping the feature.

### MAVEN-PLUGIN-DISCOVERY-9 — The scan result is de-duplicated and ordered by groupId, artifactId, version
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-7

Two jars naming the same handler GAV collapse into one entry (record equality), and the list is sorted by `(groupId, artifactId, version)` whatever the input order, so downstream resolution and the oracle are reproducible.

### MAVEN-PLUGIN-DISCOVERY-10 — The scanner is Maven-agnostic and data-only, reads UTF-8 and returns an immutable snapshot
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6

`scan` takes plain `Path`s, not a `MavenProject`, so the core stays unit-testable with real jars and mirrors "the engine knows nothing about Maven". Jars are opened as data through `java.util.jar.JarFile`: no `ClassLoader` is built and no application class is loaded (the no-leak invariant). The descriptor is decoded as UTF-8 through `Properties.load(Reader)`,. The result is `List.copyOf`, not a live list.

### MAVEN-PLUGIN-DISCOVERY-11 — Discovery walks the project's resolved transitive artifact set and keeps only real jar files
- **kind:** info

`HandlerLayerBuilder` maps `project.getArtifacts()` (the fully resolved transitive set, not only declared dependencies, so a light lib pulled in transitively is found) to jar paths. An artifact with no file, a non-file, or a name not ending in `.jar` is skipped: a reactor sibling can resolve to its `target/classes` directory, and the scanner opens every entry as an archive. The calling Mojo must declare a `requiresDependencyResolution` of at least `COMPILE` so the files are present; the resolved contents follow whichever scope the calling goal declared.

### MAVEN-PLUGIN-DISCOVERY-12 — Each discovered handler GAV is resolved with its transitive closure through Maven Resolver
- **kind:** info
- **depends:** MAVEN-PLUGIN-DISCOVERY-11, MAVEN-PLUGIN-QUALITY-2

For every `HandlerCoordinates`, `HandlerLayerBuilder` builds a `DefaultArtifact(g, a, "jar", v)` and a `CollectRequest` with the literal `compile` scope over the project's remote repositories, resolves it with no dependency filter (the whole transitive closure) through the injected `RepositorySystem`, and collects the resolved files. An unresolvable handler, or one of its transitives, throws `MojoExecutionException` naming the handler GAV. `RepositorySystem` is injected by JSR-330 `@Inject` (the non-deprecated replacement for `@Component`); `maven-resolver-api` and `javax.inject` are `provided` (MAVEN-PLUGIN-QUALITY-2).

### MAVEN-PLUGIN-DISCOVERY-13 — The handler layer exposes exactly the given jars in the given order and delegates parent-first
- **kind:** req
- **depends:** FRAMEWORK-DISCOVERY-5, ENGINE-DISCOVERY-4

`HandlerRealmComposer.newHandlerLayer(jars, parent)` returns a `URLClassLoader` whose URLs equal the input jars in input order (each built as file, URI, URL so spaces and special characters are escaped) and whose parent is the given loader. Delegation is parent-first: a class present only in a handler jar loads through the layer, a class present in the parent resolves to the parent's copy. The caller owns the returned loader and must close it.

### MAVEN-PLUGIN-DISCOVERY-14 — Parent-first delegation is load-bearing, so no jar filtering of the handler layer is needed
- **kind:** info
- **depends:** MAVEN-PLUGIN-DISCOVERY-13

`Handler` and the engine, bytecode and model types resolve to the single plugin-realm copy, so `ServiceLoader` raises no `ClassCastException` (one class identity). A handler's own transitive `kekrop-engine`, `kekrop-bytecode` and `kekrop-model` jars on the handler layer are harmless duplicates the realm shadows. The handlers found through the layer stay off the application runtime classpath: the handler layer sits below the realm and above the leaf, and nothing of it is shipped.

### MAVEN-PLUGIN-DISCOVERY-15 — A single dependency on a light kekrop-feature lib is enough for generate to weave with its handler
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-12, MAVEN-PLUGIN-DISCOVERY-4

A project that declares only the light lib and the plugin once, with no plugin `<dependencies>`, gets its trigger-annotated class rewritten: the plugin finds the descriptor in the resolved dependencies and resolves the handler (and its transitives) itself.The handler artifact is absent from the application: nothing named after it exists under `target/`. The rewritten class passes `ClassFile.verify` and keeps its opaque original body.

### MAVEN-PLUGIN-DISCOVERY-16 — A dependency with an invalid handler descriptor fails the build with a Mojo message
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-8, MAVEN-PLUGIN-GENERATE-5

When a project dependency ships a present but invalid descriptor (`handler = not:enough`, two segments), the `generate` build fails with `MojoExecutionException` whose message starts `Kekrop found an invalid handler descriptor on the project's dependencies`.The scanner's message follows that prefix (MAVEN-PLUGIN-DISCOVERY-8, MAVEN-PLUGIN-GENERATE-5). The scanner's `HandlerDescriptorException` is wrapped by the Mojo, not by the scanner or `HandlerLayerBuilder`, so the Maven-agnostic core never throws a Maven type.

### MAVEN-PLUGIN-DISCOVERY-17 — A scanned handler of groupId org.kekrop.framework whose version differs from the plugin version fails the build before handler resolution
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-7, MAVEN-PLUGIN-DISCOVERY-12, MAVEN-PLUGIN-DISCOVERY-16, FRAMEWORK-DISCOVERY-9

When the handler layer is built (`HandlerLayerBuilder.build`, the seam shared by `generate`, `generate-test` and `seal-schema-changes`) and after the descriptor scan, the version of every scanned handler of groupId `org.kekrop.framework` is compared with the plugin's own version before any handler is resolved. Any difference throws `MojoExecutionException` whose message starts with the stable prefix `Kekrop version mismatch` and names the lib jar carrying the descriptor, the handler `groupId:artifactId:version` it names and the plugin's version, and tells the user to align the Kekrop versions. All three goals fail the same way. No resolver error for the mismatched handler appears. This is a Kekrop-version check, not an SPI version check (FRAMEWORK-DISCOVERY-9).

### MAVEN-PLUGIN-DISCOVERY-18 — The version check leaves matching versions, other groupIds and hand-wired handlers unchanged
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-17, MAVEN-PLUGIN-DISCOVERY-15

A handler whose version equals the plugin's own version passes and the build behaves as before. A handler of any other groupId is never compared: its version is its author's, not Kekrop's. The groupId is the literal `org.kekrop.framework` and the comparison is an exact string match with no version normalisation, so a fork or a relocated build under another groupId is not covered. A handler wired by hand into the plugin's `<dependencies>` has no descriptor and is out of scope of the check: the user writes its version next to the plugin's.

### MAVEN-PLUGIN-DISCOVERY-19 — The plugin version is read from the plugin itself and a version mismatch is never downgraded to a warning
- **kind:** info
- **depends:** MAVEN-PLUGIN-DISCOVERY-17, MAVEN-PLUGIN-DISCOVERY-4, MAVEN-PLUGIN-DISCOVERY-14

The plugin's own version is read from the resource `org/kekrop/maven/kekrop-plugin.properties`, whose `version=${project.version}` is stamped by Maven resource filtering in the plugin's `pom.xml`, never hand-typed. All Kekrop modules are released together under one version, so a boxed lib and a plugin of different versions are always a user configuration error: the handler of the lib's version would run against the plugin's own engine, bytecode and model (shadowed parent-first, MAVEN-PLUGIN-DISCOVERY-14) and give a linkage error deep in the build or silently different codegen. A version mismatch is never downgraded to a warning.

### MAVEN-PLUGIN-DISCOVERY-20 — The jar named by a version-mismatch message may vary between builds
- **kind:** info
- **depends:** MAVEN-PLUGIN-DISCOVERY-17

Known limitation: when two jars carry the same handler descriptor, `HandlerDescriptorScanner.scanWithJars` reports the first jar in the iteration order of its input, which comes from the project's artifact set and has no documented order, so the jar named in the `Kekrop version mismatch` message can vary between builds. The failure itself is deterministic: the verdict, the handler list and the resolution order do not depend on it, as the map is sorted by coordinates.

### MAVEN-PLUGIN-DISCOVERY-21 — A handler wired by hand beside the descriptor that names it gives the same build, and the handler runs once
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-9, MAVEN-PLUGIN-DISCOVERY-15, MAVEN-PLUGIN-GENERATE-3, ENGINE-CHAIN-4

A project whose dependency carries a descriptor naming a handler and whose plugin `<dependencies>` also list that same handler builds with the same result as the same project with the handler wired by hand and the descriptor absent: the same generated classes, rewritten classes and services files. Each class is handled by that handler once, so nothing it generates or rewrites is doubled and the build is not refused for two owners of one annotation (ENGINE-CHAIN-4). The same holds for `generate-test`.

### MAVEN-PLUGIN-DISCOVERY-22 — A descriptor that reaches the build only transitively changes nothing in a build whose classes use no feature of it
- **kind:** req
- **depends:** MAVEN-PLUGIN-DISCOVERY-11, MAVEN-PLUGIN-DISCOVERY-15, LOGGER-HANDLER-DISCOVERY-5

The scan walks the resolved transitive artifacts (MAVEN-PLUGIN-DISCOVERY-11), so a descriptor on a dependency of a dependency counts. `kekrop-lifecycle` depends on `kekrop-logger`, so the logger descriptor reaches nearly every project. A build whose classes carry no `@Loggable` produces the same classes and services files as the same build without that descriptor among its dependencies: the logger handler is loaded and rewrites nothing.
