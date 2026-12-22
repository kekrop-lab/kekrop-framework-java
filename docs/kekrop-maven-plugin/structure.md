### MAVEN-PLUGIN-STRUCTURE-1 — The plugin is a thin facade that transforms nothing itself and hands all work to the engine
- **kind:** info
- **depends:** FRAMEWORK-FLOW-2, FRAMEWORK-MODULES-2, MAVEN-PLUGIN-UNPROCESSED-3

After compilation the Mojo takes the folder of `.class` files and the project classpath, builds a class loader and calls the engine; all transformation lives in `kekrop-engine`, which knows nothing about Maven and can run from a plain `main()`. The plugin adds only what is Maven-specific or must run one step after the engine: handler discovery and resolution, the idempotent-re-run bracket, the services-file writer, the check for unprocessed dependencies (MAVEN-PLUGIN-UNPROCESSED-3), and the goals below. Nothing in the framework depends on the plugin, which is declared in the consumer's `<build>` and never ships into the application's runtime classpath.

### MAVEN-PLUGIN-STRUCTURE-2 — Five goals under the kekrop prefix, one Mojo each
- **kind:** info
- **depends:** MAVEN-PLUGIN-STRUCTURE-1, MAVEN-PLUGIN-GENERATE-1, MAVEN-PLUGIN-GENERATETEST-1, MAVEN-PLUGIN-CONFIG-1, MAVEN-PLUGIN-PACKAGING-1, MAVEN-PLUGIN-RELEASE-1

The plugin has five goals: `generate` (MAVEN-PLUGIN-GENERATE-1), `generate-test` (MAVEN-PLUGIN-GENERATETEST-1), `config-example` (MAVEN-PLUGIN-CONFIG-1), `package-app` (MAVEN-PLUGIN-PACKAGING-1) and `seal-schema-changes` (MAVEN-PLUGIN-RELEASE-1), under the goal prefix `kekrop` (`mvn kekrop:<goal>`). Each goal is a separate Mojo because a Mojo execution has one resolution scope and one default phase; every Mojo is `threadSafe`.

### MAVEN-PLUGIN-STRUCTURE-3 — Only the Maven-specific code is the thin Maven layer
- **kind:** info
- **depends:** MAVEN-PLUGIN-STRUCTURE-1, MAVEN-PLUGIN-TESTING-3

Everything that does not need a `MavenProject` is Maven-agnostic and can be tested without Maven; only the handler-layer builder and the generation pipeline shared by several goals are Maven-specific.

### MAVEN-PLUGIN-STRUCTURE-4 — The Maven-agnostic core signals failures with unchecked exceptions that the Mojos wrap
- **kind:** info
- **depends:** MAVEN-PLUGIN-STRUCTURE-3, MAVEN-PLUGIN-DISCOVERY-8, MAVEN-PLUGIN-PRISTINE-6, MAVEN-PLUGIN-GENERATE-5

The core never uses `MojoExecutionException`: it signals failures with unchecked exceptions (MAVEN-PLUGIN-DISCOVERY-8, MAVEN-PLUGIN-PRISTINE-6) that the Mojos wrap into `MojoExecutionException` (MAVEN-PLUGIN-GENERATE-5). The engine log is forwarded to the Maven log.

### MAVEN-PLUGIN-STRUCTURE-6 — Resource filtering covers the whole src/main/resources directory of the plugin
- **kind:** info
- **depends:** MAVEN-PLUGIN-DISCOVERY-19

The `<resources>` block of `kekrop-maven-plugin/pom.xml` filters the whole `src/main/resources` directory, which holds exactly one file, `org/kekrop/maven/kekrop-plugin.properties` (`version=${project.version}`), the file meant to be filtered. Any resource added there must be checked for `${...}` and `@...@` text, or moved out of the filtered set.
