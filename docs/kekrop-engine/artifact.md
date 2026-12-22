### ENGINE-ARTIFACT-1 — Context.registerBuildArtifact registers a build-time-only artifact that is never packaged
- **kind:** info
- **depends:** ENGINE-SPI-4

`registerBuildArtifact(relativePath, content)` is a feature-agnostic sink for bytes describing the build itself, nothing about it mentions schema changes or `ForgottenEntryOracle`. Mirroring `registerResource` (a `path -> bytes` sink materialized at end of run), it is written outside the compiled-output folder, so a default `maven-jar-plugin` run never packages it. It is a `default` method (ENGINE-SPI-4).

### ENGINE-ARTIFACT-2 — A registered build artifact is written under the kekrop sibling directory of classesDir
- **kind:** req
- **depends:** ENGINE-ARTIFACT-1

The world exposes a registered artifact under `classesDir.resolveSibling("kekrop")` resolved against the caller's path, and a live `KekropEngine.run` writes it there with the registered content and not inside `classesDir`. For a real Maven module this is `target/kekrop/`, sibling to `target/classes`.

### ENGINE-ARTIFACT-3 — Registering a build artifact twice, or over an existing file, overwrites it
- **kind:** req
- **depends:** ENGINE-ARTIFACT-1

A second registration of the same path in one run replaces the first (last write wins, a plain `Map.put` with no "already registered" check), and a file already on disk at the target does not make the registration fail; it is not rejected, the latest content is simply what end-of-run write-back writes there.

### ENGINE-ARTIFACT-4 — A blank, absolute or escaping artifact path is rejected and the content is cloned
- **kind:** req
- **depends:** ENGINE-ARTIFACT-1

`registerBuildArtifact` throws `EngineException` for a blank path, an absolute path, and a path whose `..` segments resolve outside the `kekrop` sibling directory once normalized; a `..` segment cancelling out inside it is accepted. The stored content is a clone made at the call.

### ENGINE-ARTIFACT-5 — The collision contract is deliberately narrower than registerResource's
- **kind:** info
- **depends:** ENGINE-ARTIFACT-3

`registerResource` and `createClass` reject any pre-existing file at their target, because a real compiler-emitted class or an unrelated build-output file must never be silently clobbered. A build-time-only artifact is never packaged, never read by anything but a later run of this same capability, and carries no compiler-original bytes a `PristineStore`-style mechanism would protect, so overwrite-own-output is enough. Consequently the artifact is deliberately never tracked by `GeneratedOutputManifest`: there is nothing here for an unclean rerun to collide against.

### ENGINE-ARTIFACT-6 — The artifact root is the same sibling directory the manifest uses
- **kind:** info
- **depends:** ENGINE-ARTIFACT-1

`ClassWorld` computes the root once, at construction, from the `GeneratedOutputManifest.MANIFEST_DIRECTORY_NAME` constant, never a second independently spelled literal that could drift from the manifest's directory and never a second competing bookkeeping directory. It is the shape `kekrop-maven-plugin`'s `PristineStore` already uses for its own build-time bookkeeping.

### ENGINE-ARTIFACT-7 — Artifacts are written at the end of the run, after resources and before the manifest
- **kind:** info
- **depends:** ENGINE-ARTIFACT-1

`KekropEngine.writeBuildArtifacts` runs immediately after `writeResources` and before the generated-output manifest is persisted, through the same `writeBytes` helper (parent directories created on demand, a located `EngineException` on I/O failure).

### ENGINE-ARTIFACT-8 — The artifact path carries no per-classesDir uniqueness tag
- **kind:** info
- **depends:** ENGINE-ARTIFACT-6, ENGINE-MANIFEST-13

Unlike the manifest file name (ENGINE-MANIFEST-13), the caller's `relativePath` is used as is under the shared `kekrop` sibling. For a real Maven module `target/` is unique per module, so the concern does not arise; it matters only where unrelated runs share one parent directory.
