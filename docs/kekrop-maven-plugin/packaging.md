### MAVEN-PLUGIN-PACKAGING-1 — The package-app goal is a separate Mojo bound to package with runtime resolution
- **kind:** info

Goal `package-app` (`KekropPackageAppMojo`): `defaultPhase = PACKAGE`, `requiresDependencyResolution = RUNTIME`, `threadSafe = true`. It is a separate goal: it needs the runtime scope (compile plus runtime, the closure that ships with a running application) and can run only once the project's own main artifact exists, which holds from `package` on, after `maven-jar-plugin`'s default binding. Neither fits `generate`'s `process-classes`/`COMPILE` binding, and `config-example` has `RUNTIME` but runs one phase too early.
It never touches handler discovery, the engine, or the project's own main artifact.

### MAVEN-PLUGIN-PACKAGING-2 — No merged or shaded jar is produced: a thin jar plus lib/ makes resource collisions structurally impossible
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-6

The framework discovers its parts through same-named resources spread over several jars (`META-INF/services/...`, `META-INF/kekrop/config-descriptor.properties`, the `handler.properties` descriptor); merging jars keeps only one copy of each such path unless every one is special-cased, silently dropping a module, config descriptor or handler. Keeping each dependency its own file under `lib/` removes the failure mode instead of patching it per file.

### MAVEN-PLUGIN-PACKAGING-3 — mainClass is required and a missing, blank or non-existent class fails the build before anything is written
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1

The parameter `mainClass` (user property `kekrop.mainClass`) is `required = true` with no default: a jar with no `Main-Class` is not runnable, so the goal never produces one. A whitespace-only configured value fails the build and no output is written: Maven's own required-parameter validation (`missing or invalid`) rejects it before `execute()` runs, so the Mojo's own `isBlank` check (`requires 'mainClass'`) is a defensive backstop ordinary `<configuration>` never reaches.
A non-blank `mainClass` whose class file is found neither in the project's main artifact nor in a packaged library also fails the build before anything is written, the output directory included. The message names the configured value and, when the main artifact holds a class of the same simple name, names that class too. A class file counts as found at its own path or under `META-INF/versions/<n>/` (a multi-release jar). Only the existence of the class file is checked, never a `main` method.

### MAVEN-PLUGIN-PACKAGING-4 — Only jar packaging is supported and any other packaging fails the build with a clear message
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1

When `project.getPackaging()` is not `jar`, `execute()` throws `MojoExecutionException`: `Kekrop's 'package-app' goal only supports 'jar' packaging; this project's packaging is '<packaging>'.`

### MAVEN-PLUGIN-PACKAGING-5 — Running before the main artifact exists fails the build with a message naming the package phase
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1

When `project.getArtifact()` has no file, or the file is not a regular file, `execute()` throws `MojoExecutionException` saying the goal found no main artifact file to copy and must be bound to or run after the `package` phase so `maven-jar-plugin` has built the jar.

### MAVEN-PLUGIN-PACKAGING-6 — Only compile and runtime scope dependencies are copied into lib/
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1

The `lib/` closure holds the project's resolved `compile` and `runtime` scope artifacts (transitives included) and never a `provided`, `test` or `system` scoped dependency.

### MAVEN-PLUGIN-PACKAGING-7 — Library selection also requires a classpath-added artifact handler and a file, and uses the base version
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGING-6

`collectLibraries` filters the scope in code as defence in depth next to the `RUNTIME` declaration, and keeps only artifacts whose `ArtifactHandler#isAddedToClasspath()` is true and whose file is non-null, mirroring `project.getRuntimeClasspathElements()`'s own filter without needing its string form. Each becomes a `LibraryArtifact(file, groupId, artifactId, baseVersion, classifier, extension)` with the artifact's `getBaseVersion()` and the extension its handler declares.

### MAVEN-PLUGIN-PACKAGING-8 — java -jar run from the output directory starts the application with every lib/ jar on its classpath
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-6, MAVEN-PLUGIN-PACKAGER-5

After `mvn package` (run twice with no `clean`), `target/app/<finalName>.jar` has the configured `Main-Class` and a `Class-Path` naming exactly the `lib/` entries present. `java -jar <finalName>.jar` with `target/app` as the working directory exits 0, and the app finds every `KekropModule` (`META-INF/services`) and config-key descriptor of every library at the identical resource paths. This is the recipe `cd target/app && java -jar <name>.jar`.

### MAVEN-PLUGIN-PACKAGING-9 — The project's own main artifact is never modified and nothing is attached to the project
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1, MAVEN-PLUGIN-PACKAGER-5

The packager only reads the main artifact (through `JarFile`) and writes a fresh copy under `outputDirectory`, so `install` and `deploy` see the artifact unchanged.

### MAVEN-PLUGIN-PACKAGING-10 — Packaging failures are wrapped into MojoExecutionException except the unreachable name collision
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGING-1, MAVEN-PLUGIN-PACKAGER-4, MAVEN-PLUGIN-PACKAGER-9

`IOException` from the packager becomes `Kekrop could not write the packaged application under '<outputDirectory>'`; `IllegalArgumentException` (the containment guard, MAVEN-PLUGIN-PACKAGER-9) becomes a `MojoExecutionException` carrying the packager's message. The `IllegalStateException` for a `lib/` file name collision is not wrapped: it is a defence-in-depth path unreachable under ordinary Maven resolution.

### MAVEN-PLUGIN-PACKAGING-11 — outputDirectory defaults to target/app and the jar is named after the project's final name
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGING-1, MAVEN-PLUGIN-PACKAGER-9

`outputDirectory` is a user-configurable parameter with default `${project.build.directory}/app` and no `readonly`. The packaged jar is `<project.build.finalName>.jar` inside it. The goal passes `project.getBasedir()` to the packager for the containment guard (MAVEN-PLUGIN-PACKAGER-9).

### MAVEN-PLUGIN-PACKAGING-12 — The goal offers neither a container image recipe nor a fat or shaded jar
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGING-2

The goal offers no container image recipe and no fat or shaded jar option. A consumer builds its own image from `target/app/`, with `lib/` as its own layer since it changes far less often than the application's thin jar.
