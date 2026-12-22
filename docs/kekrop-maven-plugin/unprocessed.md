### MAVEN-PLUGIN-UNPROCESSED-1 — generate marks the compiled output of every module it processed
- **kind:** req
- **depends:** MAVEN-PLUGIN-GENERATE-2, MAVEN-PLUGIN-GENERATE-8

A `generate` pass that completes successfully writes the marker resource `META-INF/kekrop/processed.properties` into the module's compiled output, whether or not it wove any class. The content is exactly the line `processed=true` ending in a line feed: no timestamp, no path and nothing that differs between modules, so a rerun without `clean` leaves the same bytes. The marker ships in the module's jar. A failed pass writes none, and a module with no compiled output directory (MAVEN-PLUGIN-GENERATE-8) gets none.

### MAVEN-PLUGIN-UNPROCESSED-2 — generate-test marks the test output it processed with the same marker
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-1, MAVEN-PLUGIN-GENERATETEST-1, MAVEN-PLUGIN-GENERATETEST-6

A successful `generate-test` pass writes the marker of MAVEN-PLUGIN-UNPROCESSED-1, same path and content, into the module's test output, so it ships in a test jar. A skipped goal and an absent test output directory write none (MAVEN-PLUGIN-GENERATETEST-6).

### MAVEN-PLUGIN-UNPROCESSED-3 — generate checks every unmarked element of the compile classpath for classes that were never processed
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-1, MAVEN-PLUGIN-GENERATE-1, MAVEN-PLUGIN-UNPROCESSED-4

`generate` looks at each element of the module's resolved compile classpath, a jar or a reactor sibling's output directory, except the module's own output directory, which is never a finding. An element that holds the marker is skipped. An element without it that holds at least one class carrying a trigger annotation (MAVEN-PLUGIN-UNPROCESSED-4) is a finding, however it was built. `generate-test` makes no such check.

### MAVEN-PLUGIN-UNPROCESSED-4 — A trigger annotation in a dependency is recognized by the marker's name, at any declaration site, with no handler needed
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-1, ENGINE-DIAGNOSTIC-4, ENGINE-PREFILTER-1

A class of a dependency carries a trigger annotation when an annotation on the class, a field, a method, a parameter or a record component has a type marked with `@KekropTrigger`, recognized as ENGINE-DIAGNOSTIC-1 does: by the marker's literal name, read from bytecode, never classloaded, the annotation type resolved from the project's classpath. A `@TableSuperclass` donor counts like a `@Table` entity. It does not matter whether a handler for the annotation is loaded. A dependency that only declares trigger annotations and uses none is not a finding, nor is an annotation whose type is absent from the classpath.

### MAVEN-PLUGIN-UNPROCESSED-5 — Any finding fails the build with one message naming every unprocessed dependency and the fix
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-3, MAVEN-PLUGIN-UNPROCESSED-4

The goal fails with an error whose message starts with the stable prefix `Kekrop found annotated classes that were never processed`. The one message names every found dependency by its `groupId:artifactId:version`, at least one class and its trigger annotation, both fully qualified, for each, and the fix: run the `generate` goal of `kekrop-maven-plugin` in that module, or rebuild that artifact with it. It is never a warning, because such a class is always broken at run time, and no setting turns the check off.

### MAVEN-PLUGIN-UNPROCESSED-6 — The check runs before the generation pass touches the output, so a failed check weaves nothing
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-5, MAVEN-PLUGIN-GENERATE-2, MAVEN-PLUGIN-GENERATE-8

The check comes before every step of the pass that reads or writes the module's output: the restore of a previous run's state, the engine run, the services files and the marker. A failed check leaves the compiled output as the goal found it. It also runs in a module that has no compiled output directory of its own, which otherwise has nothing to weave (MAVEN-PLUGIN-GENERATE-8).

### MAVEN-PLUGIN-UNPROCESSED-7 — A dependency without trigger annotations never fails the build, however unreadable its classes are
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-4, ENGINE-DIAGNOSTIC-6

The scan of an unmarked dependency is best-effort: a class file that the Class-File API cannot parse, and an annotation type that cannot be read, count as carrying no trigger. A jar whose readable classes carry no trigger annotation, malformed or unsupported ones beside them included, passes and nothing is logged about it. A third-party jar and the framework's own published jars pass.

### MAVEN-PLUGIN-UNPROCESSED-8 — The check rules out a class by its constant pool before reading anything costlier
- **kind:** info
- **depends:** MAVEN-PLUGIN-UNPROCESSED-7

Most of a compile classpath is third-party classes without any trigger annotation, so the check must not parse the method bodies of a class whose constant pool already shows that it names no trigger annotation.

### MAVEN-PLUGIN-UNPROCESSED-9 — A dependency that falls under this check and the table description check gets this check's error only
- **kind:** req
- **depends:** MAVEN-PLUGIN-UNPROCESSED-5, MAVEN-PLUGIN-UNPROCESSED-6, DATABASE-HANDLER-MODEL-6

An unmarked dependency with trigger annotations, a forgotten entity module included, fails with the message of MAVEN-PLUGIN-UNPROCESSED-5; the engine does not run, so the table model checks say nothing. A dependency that registers entity registrars without a table description and is not a finding here, because it carries the marker or no trigger annotation, fails with the database error of DATABASE-HANDLER-MODEL-6.

### MAVEN-PLUGIN-UNPROCESSED-10 — Some forgotten modules are not diagnosed, and the marker says only that a pass ran over the output
- **kind:** info
- **depends:** MAVEN-PLUGIN-UNPROCESSED-1, MAVEN-PLUGIN-UNPROCESSED-3, ENGINE-DIAGNOSTIC-2

Accepted limits. A project in which no module depending on the forgotten one runs `generate` is not diagnosed. A dependency of runtime or test scope is not on the checked classpath. A shaded jar that carries another module's marker is skipped. A marker left in an output directory that was not cleaned after the plugin was removed from the module hides it. The marker does not say which handlers were loaded: a forgotten handler is reported by the warning of ENGINE-DIAGNOSTIC-2 in the module itself.
