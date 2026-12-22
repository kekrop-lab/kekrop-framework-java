### MAVEN-PLUGIN-PACKAGER-1 — The package-app goal writes a thin app jar and a lib/ directory under the output directory
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGING-1, MAVEN-PLUGIN-PACKAGING-3, MAVEN-PLUGIN-PACKAGER-5

The packager first checks that the class file of `mainClass` exists in the main artifact or in a library (MAVEN-PLUGIN-PACKAGING-3) and fails before touching the output directory when it does not; it then clears the output directory, copies every runtime library into `<outputDirectory>/lib/` under its computed name and writes `<outputDirectory>/<finalName>.jar`: a copy of the main artifact's entries whose manifest is rewritten (MAVEN-PLUGIN-PACKAGER-5). It is a Maven-agnostic seam with no `MavenProject`, and it logs one info line when it is done.

### MAVEN-PLUGIN-PACKAGER-2 — A library is copied as groupId-artifactId-baseVersion with an optional classifier and its extension
- **kind:** req

The library file name is `groupId-artifactId-baseVersion[-classifier].extension`; the classifier segment is omitted when the classifier is `null` or blank. For example `g-a-1.0.jar`, `g-a-1.0-sources.jar`, `org.example-dep-b-2.0-linux-x86_64.jar`. The groupId keeps names collision-free across groups, and the base version, never the resolved and possibly timestamped SNAPSHOT version, keeps the name stable across rebuilds.

### MAVEN-PLUGIN-PACKAGER-4 — Two libraries that map to the same lib/ file name fail with IllegalStateException before anything is copied
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-2

`packageApp` derives every library's target name first and throws `IllegalStateException` naming `lib/<file name>` (and, in its message, both source files) when two distinct libraries compute the same name, instead of letting one copy win. Ordinary Maven resolution carries at most one version per `groupId:artifactId:type:classifier`, so this path is unreachable in a real build: it is defence in depth against the bug class the naming rule exists to remove, never an expected runtime path.

### MAVEN-PLUGIN-PACKAGER-5 — The app jar's manifest gets Main-Class and a Class-Path of the sorted lib entries and keeps every other original attribute
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-1, MAVEN-PLUGIN-PACKAGER-12

The rewritten manifest is a copy of the original with `Main-Class` set to `mainClass` and `Class-Path` set to the `lib/<name>` entries of all libraries, separated by single spaces, in the order of MAVEN-PLUGIN-PACKAGER-12. Every other original attribute survives (checked with `Implementation-Title`). The source jar is only read: its bytes are identical after packaging.

### MAVEN-PLUGIN-PACKAGER-6 — With no runtime dependency the app jar carries no Class-Path at all
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-5

When `libraries` is empty the `Class-Path` attribute is removed, never set to an empty string and never kept from an original manifest that carried one: the app jar's `Class-Path` is always exactly what the current run computed, never inherited.

### MAVEN-PLUGIN-PACKAGER-7 — A re-run without clean drops a removed dependency and reproduces the tree
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-1, MAVEN-PLUGIN-PRISTINE-2

`packageApp` owns the whole output directory and deletes what a previous run left (recursively, children first; nothing happens when it does not exist yet) before writing, so a dependency removed from the pom does not linger in `lib/` and the second run produces the tree of the current inputs. This is simpler than `PristineStore` (MAVEN-PLUGIN-PRISTINE-2) because nothing here is rewritten in place and every produced file is written fresh each run.

### MAVEN-PLUGIN-PACKAGER-8 — A Class-Path entry is a percent-encoded relative URL
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-5

`encodeClassPathEntry` encodes the unsafe characters of the path, at minimum a space as `%20` (`lib/my file.jar` becomes `lib/my%20file.jar`), through `new URI(null, null, path, null).toASCIIString()`, keeping the `/` separators literal; an already safe entry such as `lib/org.example-dep-1.0.jar` is unchanged. A `URISyntaxException` becomes an `IllegalStateException`.

### MAVEN-PLUGIN-PACKAGER-9 — packageApp refuses an outputDirectory that is the project base directory or one of its ancestors
- **kind:** req

`packageApp` absolutizes and normalizes both paths and throws `IllegalArgumentException` before touching the filesystem when the base directory starts with the output directory, that is when the output directory equals the base directory or is any ancestor of it (the message names both and says to point `outputDirectory` inside `target/` or elsewhere outside the project). A location inside `target/` and a sibling directory outside the project are accepted. Only the base directory and its ancestors are refused, because wiping either destroys the project's sources; any other location is accepted, as `maven-clean-plugin` accepts its `directory` parameter.

### MAVEN-PLUGIN-PACKAGER-10 — Class-Path line wrapping is left to java.util.jar.Manifest and never done by hand
- **kind:** req
- **depends:** MAVEN-PLUGIN-PACKAGER-5

One logical `Class-Path` string is handed to a real `Manifest`, which folds it into 72-byte continuation lines on write and unfolds it on read. With enough libraries to exceed the wrap width, the raw manifest bytes do not contain the unwrapped `Class-Path` value, while the parsed attribute reads back as the single unwrapped line.

### MAVEN-PLUGIN-PACKAGER-11 — The jar copy keeps the entries and their times and writes the rewritten manifest first
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGER-5

The rewritten manifest is written first, so the original `META-INF/MANIFEST.MF` entry is skipped (copying it too would be a duplicate-entry write). Every other entry is copied by name with its original modification time, directories included. The parent directory of the target jar is created when missing. When the source jar has no manifest a new one is used, and `Manifest-Version: 1.0` is added when the original lacks it.

### MAVEN-PLUGIN-PACKAGER-12 — Library copies are made in sorted file-name order from names computed up front
- **kind:** info
- **depends:** MAVEN-PLUGIN-PACKAGER-4

Names are derived into an insertion-ordered map first, so a naming collision is found before any file is copied, and the `Class-Path` is built from the same list of names, sorted by file name, that the files were written under. Copies use `REPLACE_EXISTING` into the freshly created `lib/`.
