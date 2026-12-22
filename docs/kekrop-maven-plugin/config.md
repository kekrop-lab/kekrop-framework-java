### MAVEN-PLUGIN-CONFIG-1 — The config-example goal is a sibling Mojo bound to process-classes with runtime resolution
- **kind:** info
- **depends:** LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-DESCRIPTOR-2

Goal `config-example` (`KekropConfigExampleMojo`): `defaultPhase = PROCESS_CLASSES`, `requiresDependencyResolution = RUNTIME`, `threadSafe = true`. It generates `target/kekrop.properties.example` from the `kekrop-lifecycle` config-key descriptors (`META-INF/kekrop/config-descriptor.properties`, read by `KekropConfigDescriptorReader`, LIFECYCLE-DESCRIPTOR-1) on the application's runtime-scope classpath (compile plus runtime scope).
It is not folded into `generate`: `generate` needs `COMPILE`, this goal needs `RUNTIME`, and one Mojo execution cannot request two resolution scopes. It never touches handler discovery, `KekropEngine` or `outputDirectory`; it needs no plugin `<dependencies>` of its own.

### MAVEN-PLUGIN-CONFIG-2 — Reading config descriptors off the application classpath is not handler discovery
- **kind:** info
- **depends:** MAVEN-PLUGIN-CONFIG-1, ENGINE-DISCOVERY-1

The invariant that handlers are found by `ServiceLoader` from the plugin's own dependencies, never the user classpath, is untouched. `config-example` reads a different, unrelated resource kind off the application's own classpath on purpose: its whole point is to describe what the application itself declares, the opposite of the handler-discovery boundary this module otherwise defends.

### MAVEN-PLUGIN-CONFIG-3 — The descriptor reader needs a real class loader, so kekrop-lifecycle is a plugin dependency
- **kind:** info
- **depends:** MAVEN-PLUGIN-CONFIG-1, LIFECYCLE-STRUCTURE-1, FRAMEWORK-LOGGING-1

Unlike `HandlerDescriptorScanner`, which reads jars as data, `KekropConfigDescriptorReader.load(ClassLoader)` calls `ClassLoader#getResources` across every jar and directory of the classpath. The plugin therefore depends directly on `kekrop-lifecycle`, which brings `kekrop-logger` and `kekrop-api` with it (LIFECYCLE-STRUCTURE-1) and nothing else of the framework, so the dependency adds nothing beyond the reader and the runtime logging facade. The plugin's own logging stays on the Maven log (FRAMEWORK-LOGGING-1). The Mojo builds one `URLClassLoader` over the resolved runtime-classpath elements purely to call `getResources`; no application class is ever loaded, and the loader is closed once the descriptors are read.

### MAVEN-PLUGIN-CONFIG-4 — The runtime loader has a null parent so the plugin's own descriptors never mix in
- **kind:** info
- **depends:** MAVEN-PLUGIN-CONFIG-3

The loader is `new URLClassLoader(classpathUrls, null)`, a deliberate exception to every other loader this plugin composes. `getResources` delegates to the parent first and then adds its own findings, so a plugin-realm parent would also report the `META-INF/kekrop/config-descriptor.properties` resources of the plugin's own `kekrop-engine`, `kekrop-lifecycle` and Maven API dependencies, silently mixing plugin resources into a file documented as describing only the application. No application class is loaded through it, so no parent is needed; with a null parent only the runtime-classpath elements are visible.

### MAVEN-PLUGIN-CONFIG-5 — The example file lists each key sorted and grouped by module with its type, description and environment variable
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-1, LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-DESCRIPTOR-2

`KekropConfigExampleWriter.write` sorts entries by full `prefix.key`, which groups them by module (the prefix is the text before the first `.`). The file opens with a three-line comment header, then per module a blank line and `# <module>`, and per key `# <key> (<type>): <description>`, `# environment: <NAME>` and the commented assignment `#<key>=<default>`. `<NAME>` is the key upper-cased (`Locale.ROOT`) with every `.` and `-` replaced by `_`. Every key is commented out. The write logs one info line.

### MAVEN-PLUGIN-CONFIG-6 — A secret key's value is never written, not even as a placeholder
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-5

A key flagged `secret` is written as `#<key>=` with nothing after the `=`: never its compiled-in default, and never a placeholder that could be mistaken for a real value. The default of a secret key appears nowhere in the file.

### MAVEN-PLUGIN-CONFIG-7 — The output is byte-identical for the same descriptors
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-5

The same descriptor set always produces the same bytes: sorted by key, a fixed `\n` line separator whatever the platform, UTF-8, nothing timestamp- or iteration-order-dependent. Writing twice over the same descriptors leaves an identical file.

### MAVEN-PLUGIN-CONFIG-8 — No descriptors means no file, and a stale file from an earlier run is removed
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-5

An application whose classpath declares no config-key descriptor gets no `kekrop.properties.example`, not an empty one. When the descriptor list is empty the writer deletes a file a previous run left (the classpath lost its last descriptor between runs) and logs one info line; with no stale file it logs one info line and writes nothing. The parent directory of a written file is created when missing.

### MAVEN-PLUGIN-CONFIG-11 — The goal scans the runtime classpath, runtime-only dependencies included, and a rerun without clean reproduces the file
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-5, MAVEN-PLUGIN-CONFIG-6

In a multi-module sandbox, a non-secret descriptor from a dependency at compile scope and a secret descriptor from a dependency at runtime scope only both appear in the app's `kekrop.properties.example`, grouped by module, with the secret value empty; running `process-classes` twice with no `clean` leaves exactly the same content.

### MAVEN-PLUGIN-CONFIG-12 — A present but invalid config-key descriptor fails the build with the Mojo's own message
- **kind:** req
- **depends:** MAVEN-PLUGIN-CONFIG-1

A project whose own `META-INF/kekrop/config-descriptor.properties` is present but invalid (a key missing its required `description`) fails with a `MojoExecutionException` whose message starts `Kekrop found an invalid config-key descriptor on the application's runtime classpath`.

### MAVEN-PLUGIN-CONFIG-13 — Other config-example failures are wrapped and the URL helper is deliberately duplicated
- **kind:** info
- **depends:** MAVEN-PLUGIN-CONFIG-12, MAVEN-PLUGIN-GENERATE-7

`DependencyResolutionRequiredException` becomes `Kekrop could not resolve the project's runtime classpath`; an `IOException` (classpath to URL, building or closing the loader, writing or removing the file) becomes `Kekrop could not build/close the runtime class loader or write 'kekrop.properties.example'`. The seven-line `toUrls` helper is copied from `KekropGenerationPipeline` rather than shared: the two goals convert different classpath scopes for different purposes and a shared seam would cost more than it saves.
