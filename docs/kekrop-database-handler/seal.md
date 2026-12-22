### DATABASE-HANDLER-SEAL-1 — SchemaChangesSealAction is a bare release-action dispatcher discovered like a handler
- **kind:** req
- **depends:** MAVEN-PLUGIN-RELEASE-1, MAVEN-PLUGIN-RELEASE-4, ENGINE-RELEASE-5, MAVEN-PLUGIN-RELEASE-7, FRAMEWORK-RELEASE-1, DATABASE-CORE-EVOLUTION-3, DATABASE-HANDLER-ORACLE-5

`@AutoService(ReleaseAction.class)`, it runs `SchemaChangesSealer.seal(ReleaseActionContext)` and nothing else. `kekrop-maven-plugin`'s `seal-schema-changes` goal finds it through `ServiceLoader` over the plugin's handler layer, so a consumer's existing dependency on `kekrop-database` already pulls it in (MAVEN-PLUGIN-RELEASE-1, MAVEN-PLUGIN-RELEASE-4, ENGINE-RELEASE-5). All database logic lives here, and the plugin and engine side stays feature-agnostic (MAVEN-PLUGIN-RELEASE-7, FRAMEWORK-RELEASE-1). Release history is a DAG of small sealed files (DATABASE-CORE-EVOLUTION-3), sealed automatically by this action; a build-time oracle that needs no database fails the build on any destructive change the change log does not cover (DATABASE-HANDLER-ORACLE-5).

### DATABASE-HANDLER-SEAL-2 — The sealer reads and writes the project's source resources tree as a plain directory
- **kind:** req
- **depends:** DATABASE-HANDLER-SEAL-1, ENGINE-RELEASE-3, ENGINE-RELEASE-4

A release action runs outside any `KekropEngine` run and receives no `Context`, so `SchemaChangesSealer` reads `ReleaseActionContext#resourcesDir()` through `ChangeLogSource.ofDirectory(Path)` and the same `SchemaChangeLogGenerator.parseAndValidateAll` as the build, with no second parser (ENGINE-RELEASE-3, ENGINE-RELEASE-4). A project with no schema-changes directory is a no-op, and several databases seal together in one call.

### DATABASE-HANDLER-SEAL-3 — The current model is read from target/kekrop/schema-changes/<db>/current-model.yaml, and a missing, unreadable or malformed artifact refuses with the fix
- **kind:** req
- **depends:** DATABASE-HANDLER-SEAL-1, DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-11

The artifact holds the merged model (DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-11), so the snapshot a release embeds contains the prefixed tables of the dependency modules as well as the module's own. The path is resolved from `ReleaseActionContext#projectBaseDir()`, which carries no build-directory field, so the standard `target/` layout is assumed. A missing artifact throws a `KekropDatabaseException` naming the path and the fix, `run a build that reaches at least 'process-classes' (an ordinary 'mvn compile' suffices) before sealing`; an unreadable file, a non-mapping document or a malformed snapshot is a named failure. Sealing right after editing an entity's Java source with no intervening build reads a stale model.

### DATABASE-HANDLER-SEAL-4 — Sealing turns current.yaml into v<version>.yaml with the heads as after, the entries verbatim, the current model as snapshot and a recomputed checksum
- **kind:** req
- **depends:** DATABASE-HANDLER-SEAL-3, DATABASE-EVOLUTION-3, DATABASE-EVOLUTION-4

For each database `after` is the sorted heads, `entries` are `current.yaml`'s raw parsed entries verbatim (never rebuilt from the domain objects, so the file is byte-for-byte what was declared), `snapshot` is the rendered current model (sorted at every level) and `checksum` is computed the way the parser verifies it, so a freshly sealed file passes verification on the next parse and an edit after sealing is refused on reparse. `current.yaml` is then replaced by `[]` and a newline. An empty `current.yaml` with no prior release still seals, since every release is a DAG node. Two heads seal as one merged release with both as `after`.

### DATABASE-HANDLER-SEAL-5 — Sealing refuses and writes nothing for a SNAPSHOT version, an existing target file, a red oracle or an invalid tree
- **kind:** req
- **depends:** DATABASE-HANDLER-SEAL-4

Each is a `KekropDatabaseException`: a `projectVersion` ending `-SNAPSHOT` (`kekrop:seal-schema-changes refuses to seal a -SNAPSHOT version ('<v>')`), a target `v<version>.yaml` that already exists for any database, a `ForgottenEntryOracle.evaluate` that finds a destructive difference or divergent heads, and a database tree that fails the build-time validation. The release id is `v` plus the project version.

### DATABASE-HANDLER-SEAL-6 — Every database is validated before anything is written for any of them, and the write phase itself is not transactional
- **kind:** req
- **depends:** DATABASE-HANDLER-SEAL-5, ENGINE-RESOURCE-8

The target-file absence check across all databases, then the current model and the oracle for each, then the content computation, all precede the first write, so a refusal for one database writes nothing for another. A real I/O failure partway through the write phase (disk full, permissions) can leave an earlier database's files written; the message says so and tells the user to inspect the tree, the posture of `Context#registerResource`'s end-of-run write-back (ENGINE-RESOURCE-8).

### DATABASE-HANDLER-SEAL-8 — The goal is run explicitly and never bound to a lifecycle phase
- **kind:** info
- **depends:** DATABASE-HANDLER-SEAL-1, MAVEN-PLUGIN-RELEASE-2, FRAMEWORK-RELEASE-2

`mvn kekrop:seal-schema-changes` is recorded in MAVEN-PLUGIN-RELEASE-2 and FRAMEWORK-RELEASE-2; a plain lifecycle build never rewrites the source tree.
