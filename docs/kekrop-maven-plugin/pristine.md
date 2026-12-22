### MAVEN-PLUGIN-PRISTINE-2 — Every run starts from the state a run after clean would see, even when an earlier run failed or was killed
- **kind:** req
- **depends:** ENGINE-RUN-15

A run restores its own earlier output from pristine copies, copies the compiler's output, lets the engine rewrite it and drops the copies of unchanged classes. This holds for `generate` and `generate-test`, after a run that succeeded, failed or was killed at any point: no class is processed twice and none is left out. Before a run writes a class file, the disk holds what the next run needs to tell apart, for that file, the compiler's original, this plugin's output and a class compiled since; clean-up in the failing process is not relied on. A class file is never left partly written, by the restore or by the engine: it holds its former bytes or the complete new ones. The restore replaces a file by the same rules as the engine's write-back (ENGINE-RUN-15). A loss of power is not covered: nothing is forced to the disk.

### MAVEN-PLUGIN-PRISTINE-3 — The pristine tree and its index live under target/kekrop, a sibling of the output directory
- **kind:** info
- **depends:** MAVEN-PLUGIN-PRISTINE-2, MAVEN-PLUGIN-GENERATETEST-3

Layout, both under `target/kekrop`, which `mvn clean` removes: `target/kekrop/pristine/<relative class path>` (the pre-generation bytes of each rewritten class) and `target/kekrop/pristine-index.properties` (per rewritten class the SHA-256 of the bytes a run writes into `target/classes`, recorded ahead of the write, plus a format-version marker). `KekropMojo` derives the root from the read-only `buildDirectory` parameter (`${project.build.directory}`) so the pristine tree is always a sibling of `outputDirectory`, never nested under it. The `generate-test` goal has its own pair (MAVEN-PLUGIN-GENERATETEST-3).

### MAVEN-PLUGIN-PRISTINE-4 — The pristine mechanism leaves nothing in the output directory and so nothing of it reaches the packaged jar
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-3, ENGINE-RUN-15

With the pristine directory and the index file as trees distinct from the output directory (the real wiring), `beforeGenerate` and `afterGenerate` leave the output directory holding only the project's own class files: no pristine copy and no index file appear under it. What a killed run left of a file staged beside its target (ENGINE-RUN-15) is removed by the next run before anything else reads the output directory, so no staged file reaches the jar of a finished build. The packaged jar built from `target/classes` therefore carries nothing from `target/kekrop`.

### MAVEN-PLUGIN-PRISTINE-5 — Restore overwrites only the plugin's own untouched output and drops every stale index entry
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-2

Restore reads what earlier runs recorded (nothing on a first run). A class file holding what this plugin wrote there, in a run that finished or one that did not, is overwritten with its pristine copy. A file holding the compiler's original stays as it is. A file holding anything else was replaced since by the compiler or another plugin: it is treated as fresh and its pristine copy and record are dropped; a record whose class file no longer exists is dropped the same way. A class compiled after any run, a failed or killed one included, is therefore never overwritten with older bytes.

### MAVEN-PLUGIN-PRISTINE-6 — A missing pristine copy behind an untouched output class fails with PristineStoreException telling the user to run mvn clean
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-5

When the index names a class whose file still matches the recorded post-generation hash (so it is the plugin's own untouched output) but the pristine copy is missing, `beforeGenerate` throws `PristineStoreException` naming the class and the missing path, and saying the `target/kekrop` state is corrupted and `mvn clean` and a rebuild are needed. The plugin does not guess a repair. It can only come from outside interference with `target/kekrop`; the Mojo wraps it into a `MojoExecutionException`.

### MAVEN-PLUGIN-PRISTINE-7 — Snapshot copies every class file and returns its pre-generation hash keyed by slash-separated relative path
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-5

After restoring, `beforeGenerate` hashes (SHA-256, lower-case hex) and copies every `.class` file under the output directory into the pristine directory under its relative path, and returns the hashes as an immutable map keyed by that path with `/` separators on every platform; the map is empty for an empty or absent output directory. The map is handed unchanged to the matching `afterGenerate`. Only `.class` files are managed; everything else under the tree is ignored. A pristine copy is writable whatever the flags of the class file, so a read-only class file never leaves a copy that blocks a later run.

### MAVEN-PLUGIN-PRISTINE-8 — Record and prune keeps the pristine copy of a rewritten class and deletes the copy of an unchanged one
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-7

`afterGenerate` re-hashes every `.class` file. A file whose hash differs from its pre-generation hash keeps its pristine copy and gets an index entry holding its new hash; a file whose hash is unchanged has its pristine copy deleted and no index entry. The index is rewritten whole each run with the format marker. A file with no pre-generation hash (created during this run) is left outside the mechanism: never indexed, never restored.

### MAVEN-PLUGIN-PRISTINE-9 — Any number of consecutive runs without clean yield the same output as one run
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-2, MAVEN-PLUGIN-PRISTINE-5, MAVEN-PLUGIN-PRISTINE-8

Any consecutive runs with no intervening `clean`, among them runs that failed or were killed at any point, restore the compiler-original bytes before generating again. A successful run that follows them gives the result of one run after `clean`: a rewrite is applied exactly once (never doubled), and the packaged jar carries it once and nothing from `target/kekrop`.

### MAVEN-PLUGIN-PRISTINE-10 — A partial recompilation and a class removed from the sources are both handled
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-5

When the compiler recompiles only some sources, the recompiled class is treated as fresh (its stale index entry dropped) while an untouched sibling is still restored. A class deleted from the sources has its index entry and pristine copy dropped (the compiler removes the stale `.class` too) and is not resurrected on a later run.

### MAVEN-PLUGIN-PRISTINE-11 — An absent or empty output directory is tolerated
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-7

`beforeGenerate` on a first run over an output directory that does not exist, or exists empty, snapshots nothing, returns an empty map and does not fail. Listing the class files of a non-existent root yields an empty list rather than an error.

### MAVEN-PLUGIN-PRISTINE-12 — A class a handler creates from scratch stays outside the mechanism and a later unclean run still succeeds
- **kind:** req
- **depends:** MAVEN-PLUGIN-PRISTINE-8, ENGINE-MANIFEST-2

A brand-new class created through `Context#createClass` has no compiler-original bytes, so `afterGenerate` neither indexes nor restores it (MAVEN-PLUGIN-PRISTINE-8). A second `generate` run without `clean` over such a handler succeeds and leaves the companion class present exactly once, valid and callable (ENGINE-MANIFEST-2). The same holds when the run that created it failed or was killed.

### MAVEN-PLUGIN-PRISTINE-13 — The index is a properties file stamped with format.version, and an index of version 1 stays readable
- **kind:** info
- **depends:** MAVEN-PLUGIN-PRISTINE-3

The file is keyed by relative class paths plus `format.version`, and carries a comment that it is plugin-managed and removed by `mvn clean`, not edited by hand. An index of version `1` lists the classes the last successful run rewrote, each with the hash of its output; whatever version the plugin writes, it restores from such an index. A class that a failed run left out of a version `1` index cannot be told from compiler output, and needs `mvn clean` or a recompilation. The plugin writes version `2`. A plugin that knows only version `1` reads that as unknown and takes rewritten classes for compiler output, so after a downgrade to it one `mvn clean` is needed. An absent index file, or one with no version or an unknown one, is read as empty: everything is copied as fresh and the run does not fail.
