### ENGINE-RESOURCE-1 — Context.registerResource is a raw byte sink materialized by the engine at the end of the run
- **kind:** info
- **depends:** ENGINE-SPI-4

`registerResource` registers a non-class file whose path is relative to the compiled-output folder (`classesDir`) and whose content is copied verbatim. It is a `default` method (ENGINE-SPI-4). The engine writes registered resources at the end of the run, immediately after the class write-back, creating parent directories on demand.

### ENGINE-RESOURCE-2 — A registered resource is written to disk with its content verbatim
- **kind:** req
- **depends:** ENGINE-RESOURCE-1

The world exposes a registered resource under its resolved target carrying its content verbatim, and a live `KekropEngine.run` writes it under `classesDir` with the registered content, which shows `writeResources` is wired into `run` and not only exercised on `ClassWorld`.

### ENGINE-RESOURCE-3 — Registering the same resolved path twice is a collision, whatever the content
- **kind:** req
- **depends:** ENGINE-RESOURCE-1

A second registration for the same resolved path throws `EngineException` naming the path and leaves the registered set unchanged, even with byte-identical content and even when the two raw spellings differ but resolve to the same file. It is never last-writer-wins and never merged. A rejected registration leaves the world unchanged.

### ENGINE-RESOURCE-4 — A resource path already occupied by a file on disk is rejected
- **kind:** req
- **depends:** ENGINE-RESOURCE-1, ENGINE-MANIFEST-3

`registerResource` throws `EngineException` when a file already exists at the resolved location under `classesDir`, the same order-independent on-disk check `createClass` runs for a class. A path the generated-output manifest recognizes as this engine's own prior output is the one exception (ENGINE-MANIFEST-3).

### ENGINE-RESOURCE-5 — A blank, absolute or escaping resource path is rejected before either collision check
- **kind:** req
- **depends:** ENGINE-RESOURCE-1

`registerResource` throws `EngineException` naming the path for a blank path, an absolute path, and a relative path whose `..` segments resolve outside `classesDir` once normalized. A `..` segment that merely cancels out within `classesDir`, such as `sub/../resource.txt`, is accepted.

### ENGINE-RESOURCE-6 — registerResource copies the content it is given
- **kind:** req
- **depends:** ENGINE-RESOURCE-1

The stored content is a clone made at registration, so a handler mutating the array it passed in afterwards, for example a scratch buffer it keeps across dispatches, does not change what is materialized.

### ENGINE-RESOURCE-7 — The registered resources are keyed by the resolved, normalized target
- **kind:** info
- **depends:** ENGINE-RESOURCE-3, ENGINE-RESOURCE-6

Keying by the raw string would let two spellings that resolve to the same real file, a redundant separator or, on Windows, `\` against `/`, pass the duplicate check as two entries and then silently collide with undetected last-writer-wins. The `LinkedHashMap<Path, byte[]>` is keyed by `classesDir.resolve(path).normalize()`, computed once at registration, in registration order. `registeredResources()` copies the map structure only and deliberately does not clone the arrays again: its sole caller reads it once at the very end of the run, after every handler has finished, and passes each array to `Files.write` without retaining or mutating it, so the registration-time clone (ENGINE-RESOURCE-6) is the one place the defense belongs.

### ENGINE-RESOURCE-8 — Registration is validated at the call and write-back is not transactional
- **kind:** info
- **depends:** ENGINE-RESOURCE-1, ENGINE-RUN-15

A registration-time failure, a collision or an invalid path, always throws from the handler's `handle()` before anything is written this run: that part is unconditional. A genuine I/O failure once end-of-run write-back has started leaves what was already written on disk (ENGINE-RUN-15).

### ENGINE-RESOURCE-9 — A handler that emits one document across many classes must accumulate it itself
- **kind:** info
- **depends:** ENGINE-RESOURCE-3

There is no accumulate-across-registrations mode: the driving case, an OpenAPI or AsyncAPI generator dispatched once per REST-endpoint class, cannot register once per dispatch. Such a handler keeps the document as state on its handler instance, created once and reused for every dispatch of the run (`HandlerLoader`), and calls `registerResource` exactly once from a single call site it controls. This is stated in the method's own Javadoc.

### ENGINE-RESOURCE-12 — A handler cannot read the project's resources through its own class loader
- **kind:** info

A handler may need to read a declarative `src/main/resources` tree at build time. `KekropMojo` hands only the leaf of a three-layer loader (plugin realm, handler layer, project classpath) to `EngineInput`, while a `Handler` class is defined by the handler layer, so `getClass().getClassLoader()` from a handler never sees the project's own `target/classes`. The leaf is held only inside `ClassWorld` and the resolvers, so a `Context` capability is needed.

### ENGINE-RESOURCE-13 — readResource returns the raw bytes of a project resource or null
- **kind:** req
- **depends:** ENGINE-SPI-4

Reading a project resource returns the file's bytes verbatim for an existing regular file under `classesDir`, and `null` for a well-formed path that does not exist and for a path naming a directory. It is a `default` method (ENGINE-SPI-4).

### ENGINE-RESOURCE-14 — listResourceNames lists the immediate children by bare name in sorted order
- **kind:** req

`Context.listResourceNames(directoryPath)` returns the bare names of the files and subdirectories directly under the directory, sorted lexicographically, non-recursive and with no marker telling file from directory. A missing directory, a path naming a file, and an empty directory all return an empty list.

### ENGINE-RESOURCE-15 — readResource and listResourceNames validate the path like registerResource
- **kind:** req
- **depends:** ENGINE-RESOURCE-13

A blank, absolute or `classesDir`-escaping path throws `EngineException` naming the path; a `..` segment that cancels out within `classesDir` is accepted.

### ENGINE-RESOURCE-16 — The read methods never fall back to the compile classpath
- **kind:** req
- **depends:** ENGINE-RESOURCE-13, ENGINE-RESOURCE-20

A resource that exists only on the run's compile classpath, not under `classesDir`, is not found by `readResource`; the dependency side is read through `readClasspathResources` (ENGINE-RESOURCE-20).

### ENGINE-RESOURCE-17 — The read scope is classesDir only, by construction
- **kind:** info
- **depends:** ENGINE-RESOURCE-13, ENGINE-RESOURCE-20

`readResource` and `listResourceNames` resolve strictly against the run's own compiled-output folder, a real directory read with `java.nio.file.Files`, never a `ClassLoader` lookup. Jar-packaged classpath entries (a dependency's bundled resources) are not covered by them, and a handler can never observe a resource of the handler layer or the plugin realm through them. A dependency's resources are a distinct, explicit capability, `readClasspathResources` (ENGINE-RESOURCE-20), as `neighbor`'s two-tier design keeps its classpath fallback a distinct, explicit case.

### ENGINE-RESOURCE-18 — Absence is data and a genuine I/O failure is an exception
- **kind:** info
- **depends:** ENGINE-RESOURCE-13

This is the read-side mirror of `registerResource`'s always-an-exception collision posture, not a copy of it. A genuine I/O failure reading or listing an existing path is a fail-fast `EngineException` naming the path, so "not found" and "a real read failure" stay distinguishable by the exception alone. The caller's own validation decides what "nothing there" means.

### ENGINE-RESOURCE-19 — listResourceNames stays minimal and feature-agnostic
- **kind:** info
- **depends:** ENGINE-RESOURCE-14, ENGINE-CHAIN-1

The engine has no opinion on what a project's resource tree means, so it adds no directory-versus-file marker that a handler can derive from the two primitives (recurse, or read and treat `null` as "not a file"). Sorting by bare name applies the same reproducibility-over-discovery-order principle as the chain tie-break (ENGINE-CHAIN-1).

### ENGINE-RESOURCE-20 — Context.readClasspathResources returns every copy of a resource held by a dependency classpath entry, each with its origin
- **kind:** req
- **depends:** ENGINE-RESOURCE-17, ENGINE-SPI-4

For a resource name as a class loader sees it, the result holds one entry per classpath entry (a dependency jar or a reactor module's output directory) that contains it: the raw bytes and the entry's file-system path as `origin`, in classpath order. The run's own compiled-output folder is skipped even when it is on the classpath. A resource no entry holds, or a run with no classpath, yields an empty list; the bytes are only read, nothing is classloaded or executed. The `Context` default throws `UnsupportedOperationException`.

### ENGINE-RESOURCE-21 — readClasspathResources searches only the project classpath, never the handler layer or the plugin realm
- **kind:** req
- **depends:** ENGINE-RESOURCE-20

Only the entries of the class loader the run was given are searched, not its parents: a resource held solely by the handler layer or the plugin realm is not found, since build tooling is never part of the project's dependency model.

### ENGINE-RESOURCE-23 — ClasspathResource holds its content by reference and the caller must not mutate it
- **kind:** info
- **depends:** ENGINE-RESOURCE-20

`ClasspathResource` stores `content` as given and returns the same array from its accessor, with no defensive copy. The caller must not mutate it.

### ENGINE-RESOURCE-22 — readClasspathResources rejects a blank, absolute or escaping path
- **kind:** req
- **depends:** ENGINE-RESOURCE-20

A blank path, a path starting with a slash or backslash, or a path with a `..` segment fails with an `EngineException`, and a `null` path with a `NullPointerException`. A resource that exists but cannot be read is a fail-fast `EngineException` naming it, while absence is an empty list.
