### ENGINE-MANIFEST-2 — A second run over the same working directory succeeds and overwrites the engine's own output
- **kind:** req

This holds after an earlier run that finished, failed or was killed at any point. A second unclean run succeeds, for a created class and for a registered resource, and when the generated content changed between the runs the file is overwritten with the new content instead of staying stale. A path produced by an earlier run that the second run does not reproduce is left on disk untouched, neither removed nor rejected. A `classesDir` whose path contains spaces or non-ASCII characters works. Without the manifest the second run would fail on the engine's own output: `createClass` and `registerResource` reject any pre-existing file at their target, and a from-scratch artifact has no pre-generation bytes for `PristineStore` to restore.

### ENGINE-MANIFEST-3 — A collision is excused only for a recorded path whose bytes still match, everything else still fails
- **kind:** req
- **depends:** ENGINE-MANIFEST-2

`createClass` and `registerResource` let a colliding path through only when the manifest names it and the file's current SHA-256 equals a value recorded for it: of the bytes the engine wrote there, or was about to write in a run that did not finish. Without the manifest the second run still collides, and a foreign file placed at a previously generated or registered path, whose bytes no longer hash to the recorded value, is still refused.

### ENGINE-MANIFEST-4 — The manifest recognizes an output before the output is written
- **kind:** info
- **depends:** ENGINE-MANIFEST-2, ENGINE-MANIFEST-3

Before a created class or a registered resource is written, the manifest on disk names its path with the hash of the bytes about to be written, and until that write is done it still recognizes the bytes it held for the path before (ENGINE-MANIFEST-3), so a run stopped at any point leaves no output of its own that the next run refuses. A run that created and registered nothing, with no prior manifest, writes none, so a build that never uses either capability leaves no trace beside `classesDir`. A hashing or manifest write failure fails the run, as every other write-back failure does.

### ENGINE-MANIFEST-5 — The manifest records one path and hash per line beside classesDir
- **kind:** info
- **depends:** ENGINE-MANIFEST-2

`GeneratedOutputManifest` persists the `classesDir`-relative, `/`-separated paths this engine produced through `createClass` or `registerResource`, each with the SHA-256 (hex) of the bytes it last wrote or is about to write. The file is `kekrop/generated-outputs-<tag>.txt`, a sibling of `classesDir` and never inside it, so it is never swept into a packaged jar. It holds one `<path> <hash>` pair per line, UTF-8, sorted by path for a deterministic diff, and the hash has no spaces so splitting on the last space recovers a path that contains one.

### ENGINE-MANIFEST-6 — Reading the manifest degrades to empty instead of failing the build
- **kind:** req
- **depends:** ENGINE-MANIFEST-5

`GeneratedOutputManifest.read` returns an empty map for a missing manifest and for a path that is a directory, and skips a malformed line. A bookkeeping read failure thus degrades to the original always-reject collision behaviour; the manifest only ever widens what a run tolerates.

### ENGINE-MANIFEST-7 — Writing the manifest round-trips, creates its directory and leaves no temp file
- **kind:** req
- **depends:** ENGINE-MANIFEST-5

`GeneratedOutputManifest.write` creates the parent directory on demand, a following `read` returns the same entries, and no temporary file remains next to the manifest.

### ENGINE-MANIFEST-8 — The manifest file location is distinct for every classesDir
- **kind:** req
- **depends:** ENGINE-MANIFEST-5

`manifestFileFor(classesDir)` is a file in the `kekrop` sibling directory of `classesDir`, and two different `classesDir` values give different files, even when they share a parent directory.

### ENGINE-MANIFEST-9 — The content hash is deterministic and sensitive to the content
- **kind:** req
- **depends:** ENGINE-MANIFEST-5

`GeneratedOutputManifest.sha256(file)` returns the same lower-case hex SHA-256 for the same content and a different value when the content differs.

### ENGINE-MANIFEST-10 — Replacing the manifest is atomic, and a broken last line does not affect the others
- **kind:** info
- **depends:** ENGINE-MANIFEST-5

When the manifest file is replaced, the new content is staged and moved into place in one step, so a process killed meanwhile leaves the old manifest or the new one complete; a leftover staged file is harmless, since only the manifest file is read. A line appended during a run may break off, by a kill or a failed write: a broken last line does not affect the others, also when a non-ASCII path is cut in the middle of a character.

### ENGINE-MANIFEST-11 — The manifest accumulates across runs in one working directory
- **kind:** info
- **depends:** ENGINE-MANIFEST-4

What a run persists is the union of what it read at start and every path it created or registered itself, never a diff, and never drops a path merely because this run's handlers did not reproduce it. After a successful run a path it touched holds the hash of what it wrote; an untouched entry carries forward. Accepted trade-off: a path a handler stops producing is remembered as engine-owned until a real `clean` removes the manifest with `classesDir`, but only as worth re-checking, because the hash is verified at the next collision.

### ENGINE-MANIFEST-12 — Path membership alone is never trusted, only the recorded content hash
- **kind:** info
- **depends:** ENGINE-MANIFEST-3

Anything could later occupy a recorded path: a user class whose name collides with a generated one (`<Entity>KekropAccess`, `ChangeLog_<db>`) or a resource copied from `src/main/resources` at the same relative path. Trusting the path alone would silently overwrite it, so the re-verified SHA-256 is the trust boundary, the one `PristineStore.restore()` already applies to a rewritten file, adapted to a from-scratch artifact.

### ENGINE-MANIFEST-13 — The manifest file name is tagged with a hash of the classesDir path
- **kind:** info
- **depends:** ENGINE-MANIFEST-8

The file name carries the first 16 hex digits of the SHA-256 of `classesDir`'s normalized absolute path. A plain sibling name is right for a Maven module's `target/classes`, since each module owns a distinct `target/`, but the engine is also driven directly over a `classesDir` whose parent is shared (a bare temporary directory), where a plain name would cross-contaminate unrelated runs. The tag is deterministic across the two runs the mechanism exists for and distinct for any two `classesDir` values.

### ENGINE-MANIFEST-14 — Rewrites of existing classes are out of scope and stay with PristineStore
- **kind:** info
- **depends:** ENGINE-MANIFEST-2, MAVEN-PLUGIN-PRISTINE-2

The manifest never covers a rewrite (`editClass`, `editNeighbor`), only a from-scratch `createClass` or `registerResource` output. In the one shipping path `KekropMojo` brackets the engine call with `PristineStore.beforeGenerate` and `afterGenerate` (MAVEN-PLUGIN-PRISTINE-2), so the engine never sees its own earlier edit as fresh user input. A raw back-to-back `KekropEngine.run` pair with no `PristineStore` bracket keeps re-applying an editing handler's prior mutation.
