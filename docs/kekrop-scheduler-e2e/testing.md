### SCHEDULER-E2E-TESTING-1 — The sandboxes' own suites are the oracle and a green profile build is the whole check
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-3

The module has no unit tests of its own at the root. Running the profile to `verify` is the check, and `kekrop-scheduler-e2e/src/it` is a configured fact-coverage test path, so a fact is covered by an ID in the sandboxes' test sources. A sandbox that fails on purpose (`invalid-every`) is green when its build fails with the expected message, and is not "fixed".

### SCHEDULER-E2E-TESTING-2 — Every assertion reads a recorded fact of the running application, never a sleep measured in periods
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-6, SCHEDULER-E2E-MECHANISM-4

Assertions read the run record of the jobs, the moments of the test module, the captured log records and `KekropMetrics.scrape()`. A suite waits for a recorded event with a bounded timeout and never sleeps for a fixed time to prove that something did not happen; an absence is shown against a recorded later event.

### SCHEDULER-E2E-TESTING-3 — The static analyzer never sees this module
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-1

Because the module sits behind the off-by-default profile, Qodana analyses it neither locally nor in the release gate.
