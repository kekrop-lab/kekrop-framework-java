### LIFECYCLE-CLASSPATH-1 — An absent kekrop.properties is tolerated and the source resolves from the environment and its defaults
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1, LIFECYCLE-CLASSPATH-6

When no `kekrop.properties` is visible on the class loader, `load` succeeds and `get(key)` is empty unless the environment supplies the value: an application that supplies every value through the environment needs no file. A file that exists but cannot be read is LIFECYCLE-CLASSPATH-6.

### LIFECYCLE-CLASSPATH-2 — More than one distinct kekrop.properties location fails the load, naming every location found
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

`KekropConfigSource.load` enumerates the file through `ClassLoader#getResources` and, when more than one distinct location exists, throws a `KekropLifecycleException` whose message names every location and says to keep exactly one file and override through environment variables. It never silently takes the first match. Known limitation: a `kekrop.properties` in both `src/test/resources` and `src/main/resources` is refused too.

### LIFECYCLE-CLASSPATH-3 — The same location reported more than once is one file, never a collision
- **kind:** req
- **depends:** LIFECYCLE-CLASSPATH-2

One directory or jar appearing twice on the classpath is a classpath-construction detail, not a second file: the file is read once and the load succeeds.

### LIFECYCLE-CLASSPATH-4 — The same real file reached under a differently-cased path is one file on a case-insensitive filesystem
- **kind:** req
- **depends:** LIFECYCLE-CLASSPATH-3, LIFECYCLE-CLASSPATH-8

Observable only where the filesystem folds case (Windows, default macOS): two `file:` URLs naming the identical on-disk file under differently-cased paths deduplicate to one, so the load succeeds and reads the file.

### LIFECYCLE-CLASSPATH-5 — Two genuinely different real files are refused and named by their canonical form
- **kind:** req
- **depends:** LIFECYCLE-CLASSPATH-2, LIFECYCLE-CLASSPATH-8

Two real `file:` locations with different content fail the load with the `KekropLifecycleException` of LIFECYCLE-CLASSPATH-2, and the message names each by the canonical form (the real path as a URI), not the raw URL text. The canonical form is also what the startup log names.

### LIFECYCLE-CLASSPATH-6 — A file that exists but cannot be read is a KekropLifecycleException with the IOException as cause
- **kind:** req
- **depends:** LIFECYCLE-CLASSPATH-1

An I/O failure while reading the one `kekrop.properties` found throws a `KekropLifecycleException` whose message contains the resource name and whose cause is the `IOException`.

### LIFECYCLE-CLASSPATH-7 — load logs exactly one line per call, found or not found, with the override count for its own prefix
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1

When the file is found the line names the prefix, `kekrop.properties`, the location of the file read and "N of this module's own value(s) overridden from the environment"; when it is not found the line says there is no such file and never mentions an override count. The two facts (found or not, and the count) are never conflated, so a consumer with no file is never told a count implying one was read. The count is per this module's `prefix`, never application-wide, and covers only keys the FILE declares under the prefix that a matching environment variable also overrides; a key of another prefix is not counted.

### LIFECYCLE-CLASSPATH-8 — Dedup canonicalizes file and jar locations per location, never by a blanket case-fold
- **kind:** req

A `file:` location is canonicalized with `Path#toRealPath` (it resolves symlinks and asks the filesystem for the on-disk spelling); a `jar:file:...!/entry` location canonicalizes only the jar file's path the same way and keeps the `!/entry` suffix verbatim, since it is an archive entry name; every other protocol compares by `URL#toExternalForm()`. Canonicalization never throws: any failure falls back to `toExternalForm()` for that location. First-seen order is kept, so the refusal message lists the locations in the order the class loader reported them.

### LIFECYCLE-CLASSPATH-16 — Dedup is never keyed on URL equality and the refusal comes before anything is read
- **kind:** info
- **depends:** LIFECYCLE-CLASSPATH-8

`URL#equals` and `hashCode` resolve the host through a blocking DNS lookup, slow and meaningless for a classpath resource, so dedup keys a `LinkedHashMap` on the canonical form. The one-file refusal is raised before any file is read.

### LIFECYCLE-CLASSPATH-15 — The load log line has a fixed wording and a failed classpath enumeration is wrapped
- **kind:** req
- **depends:** LIFECYCLE-CLASSPATH-7

Found: `config[<prefix>]: 'kekrop.properties' found on the classpath at <location>, <N> of this module's own value(s) overridden from the environment.` Not found: `config[<prefix>]: no 'kekrop.properties' on the classpath; this module resolves from the environment and its own defaults only.` A value the environment alone supplies for a key the file never declares is not counted, because `load` cannot know it in advance. An `IOException` while enumerating the classpath is wrapped in a `KekropLifecycleException` naming the resource.
