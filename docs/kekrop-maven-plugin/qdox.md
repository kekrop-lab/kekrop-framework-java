### MAVEN-PLUGIN-QDOX-1 — No source under src/main/java may use the array-type annotation position
- **kind:** info

No source under `kekrop-maven-plugin/src/main/java` may use the array-type annotation position (`URL @NotNull []`), although the project-wide rule requires exactly that form elsewhere: this is the one module where it is inverted. The module is `<packaging>maven-plugin</packaging>`, so `maven-plugin-plugin:descriptor` parses the sources with QDox (maven-plugin-tools 3.15.1), which does not understand a type annotation in that position and fails the build with a `syntax error` at the annotation's column. `javac` accepts the same source, so the failure is invisible to the compiler gate and appears only at descriptor generation.
The scope is the whole `src/main/java`, not only Mojo classes: a probe in `HandlerRealmComposer`, which is not a Mojo, failed identically.

### MAVEN-PLUGIN-QDOX-3 — The array-nullability build guard exempts this module's src/main and ideally would reject the array-type position there
- **kind:** info
- **depends:** MAVEN-PLUGIN-QDOX-1

The guard that bans the modifier form of a primitive-array nullability annotation (`build-support/CheckArrayNullability.java`, run from the root `pom.xml` at `validate`) excludes the whole `kekrop-maven-plugin/src/main` tree, checked before any other matching. A naive guard would demand an unbuildable form or fire forever. `kekrop-maven-plugin/src/test` carries no such reason (QDox parses only main sources) and is scanned like every other module's tests.
