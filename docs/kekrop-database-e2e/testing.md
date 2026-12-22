### DATABASE-E2E-TESTING-1 — The sandboxes' own failsafe suites are the oracle and a green sandbox build is the whole check
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-7, DATABASE-E2E-CI-4, DATABASE-E2E-SANDBOX-11

The module has no unit tests of its own at the root. Running a sandbox to `verify` (or, for the forgotten-entry fixture, to the expected failure at `process-classes`) is the check; for a build-only sandbox the check is its `verify.groovy` (DATABASE-E2E-SANDBOX-11); the one plain JUnit unit suite, the Prometheus parser's, runs under the sandbox's default `test` phase. `kekrop-database-e2e/src/it` is a configured fact-coverage test path, so a fact is covered by an ID in a sandbox's test sources. The oracle for the whole rig is the `docs-facts-check` CI job together with the `database-e2e` job (DATABASE-E2E-CI-4).
