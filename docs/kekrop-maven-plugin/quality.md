### MAVEN-PLUGIN-QUALITY-1 — The zero-warnings bar is measured under -Xlint:all
- **kind:** info

The "zero compiler warnings" bar for this module, and through the parent-pom gate for every module, is measured under `-Xlint:all`, not default `javac` flags. For example the exception classes pin a `serialVersionUID` with `@Serial` to keep the strict-lint build free of the `[serial]` warning.

### MAVEN-PLUGIN-QUALITY-2 — The Maven runtime libraries are provided, so their transitives are never shipped in the plugin artifact
- **kind:** info

`maven-plugin-api`, `maven-core`, `maven-plugin-annotations`, `maven-resolver-api` and `javax.inject` are all `provided`: the running Maven supplies them, and their transitive libraries (`plexus-utils` among them) are never shipped in the plugin artifact.
