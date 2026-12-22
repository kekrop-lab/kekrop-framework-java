### DATABASE-E2E-DEPENDENCY-1 — Five build-only sandboxes prove that the change-log module's build-time model includes its dependency modules' entities
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1, DATABASE-HANDLER-MODEL-4, DATABASE-E2E-SANDBOX-11

`dependency-entities-forgotten-entry-app`, `dependency-entities-covered-entry-app`, `dependency-entities-seal-app`, `dependency-entities-duplicate-table-app` and `dependency-entities-legacy-jar-app`. Each is a nested reactor of one or more entity modules and an assembling module `app` that holds the change log of database `dep_model` and declares no entity of its own. They need no PostgreSQL: the proof is the build result, the build log or a written file, asserted by the sandbox's `verify.groovy` (DATABASE-E2E-SANDBOX-11).

### DATABASE-E2E-DEPENDENCY-2 — A dependency entity's forgotten change-log entry fails the assembling module's build with the suggested entry
- **kind:** req
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-E2E-EVOLUTION-2, DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-5

The entity module renames a column that the assembling module's sealed release declares, with no entry in its `current.yaml`. The build of the reactor fails in `app`, and the log carries the oracle's `rename-column` suggestion naming the dependency's prefixed table; a failure of any other module or for any other cause is not accepted. The sealed release file was produced by the real seal goal against the entity's earlier shape, never typed by hand.

### DATABASE-E2E-DEPENDENCY-3 — The same dependency change with a matching entry builds, and the vacuous INFO line names only the database with no sealed release
- **kind:** req
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-1

With a matching `rename-column` entry in `current.yaml`, the reactor ends in `BUILD SUCCESS`. `app` also holds a second database without any sealed release: its build log carries the INFO line of DATABASE-HANDLER-ORACLE-1 for that database and not for the sealed one, so the covered check demonstrably ran against a sealed release.

### DATABASE-E2E-DEPENDENCY-4 — Sealing in the assembling module writes a snapshot that contains the dependency entity's prefixed table
- **kind:** req
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-SEAL-3

The sandbox runs `kekrop:seal-schema-changes` in the reactor, whose version is a release version, and reads the sealed release file the goal wrote in `app`. Its snapshot must contain the dependency entity's table under the prefixed physical name. The build result alone proves nothing here, since a seal over an empty model also succeeds.

### DATABASE-E2E-DEPENDENCY-5 — The same physical table in two entity modules fails the assembling module's build naming the table and both origins
- **kind:** req
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-HANDLER-MODEL-5

Two entity modules declare entities that resolve to one physical table. The build fails in `app`, and the error lines name the table and both modules. The sandbox pins this observable content, not the exact message wording.

### DATABASE-E2E-DEPENDENCY-6 — A dependency with an entity registrar and no model description fails the assembling module's build naming that artifact
- **kind:** req
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-HANDLER-MODEL-6

The dependency is a hand-made module that registers a `KekropEntityRegistrar` service and ships no description, as a module built by an earlier framework version does. The build fails in `app`, and the error lines name that dependency artifact. The sandbox pins this observable content, not the exact message wording.

### DATABASE-E2E-DEPENDENCY-7 — A sandbox that expects a build failure pins the failing module and the cause
- **kind:** info
- **depends:** DATABASE-E2E-DEPENDENCY-1, DATABASE-E2E-SANDBOX-11

The invoker treats an expected failure as the success condition, which passes on any cause. The `verify.groovy` of each failing sandbox therefore requires the failure in the assembling module `app` and the cause-specific content in the log, so an unrelated build failure turns the sandbox red.
