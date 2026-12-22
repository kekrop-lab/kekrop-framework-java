### MAVEN-PLUGIN-TESTING-1 — The plugin is tested by integration in a sandbox built by a real Maven, not by a Mojo unit test
- **kind:** info

The value lives in a real build, not in mocking the Maven API. The plugin is exercised by small sandbox projects built by `maven-invoker` against the freshly installed plugin, so the Mojo `execute()` bodies and the generation pipeline have no unit test of their own. A failure sandbox pins the cause of the failure, not just a failed build.

### MAVEN-PLUGIN-TESTING-2 — The not-yet-built plugin is never applied to a sibling module of the same reactor build
- **kind:** info
- **depends:** MAVEN-PLUGIN-TESTING-1

That is brittle, because the plugin artifact does not exist yet when the sibling compiles. The sandbox is a separate project the invoker builds against the freshly installed plugin in an isolated repository.

### MAVEN-PLUGIN-TESTING-3 — Maven-agnostic seams are unit-tested directly with JUnit 5 and AssertJ over real files
- **kind:** info
- **depends:** MAVEN-PLUGIN-TESTING-1

The "no Mojo unit test" rule targets the Mojo and the Maven API specifically, so a Maven-agnostic class is unit-tested directly: fabricated jars and trees in `@TempDir`, no `MavenProject`, no mocks. Real Aether resolution is an infrastructure boundary and is proven by the sandboxes, not by a mocked Mojo.

### MAVEN-PLUGIN-TESTING-4 — Sandboxes run against the freshly installed plugin in an isolated repository
- **kind:** info
- **depends:** MAVEN-PLUGIN-TESTING-1

The sandboxes are built by the invoker against the plugin just installed, in an isolated local repository, so a sub-build never uses a stale copy; a sandbox inspects `.class` bytes through the Class-File API and never classloads the user class.
