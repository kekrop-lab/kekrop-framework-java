### MAIL-E2E-TESTING-1 — The sandbox's own failsafe suites are the oracle and a green sandbox build is the whole check
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-3, MAIL-E2E-CI-2

The module has no unit tests of its own at the root. Running the sandbox to `verify` is the check, and `kekrop-mail-e2e/src/it` is a configured fact-coverage test path, so a fact is covered by an ID in the sandbox's test sources. The oracle for the whole rig is the `docs-facts-check` CI job together with the `mail-e2e` job (MAIL-E2E-CI-2).

### MAIL-E2E-TESTING-2 — Every scenario asserts through Mailpit's HTTP API or the outbox table
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-4

No suite asserts on a captured log line, on an in-process connector or on the absence of an exception. A suite starts from a clean state, so a message of an earlier scenario cannot satisfy a later assertion.

### MAIL-E2E-TESTING-3 — The static analyzer never sees this module and its evidence is the green mail-e2e job
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-1

Because the module sits behind the off-by-default profile, Qodana analyses it neither locally nor in the release gate.
