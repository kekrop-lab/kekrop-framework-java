### SCHEDULER-TESTING-1 — Tests use JUnit 5 and AssertJ with hand-written registrars and the internal clock seam, without wall-clock waits measured in periods
- **kind:** info
- **depends:** SCHEDULER-TIMING-5

The module declares only JUnit 5 and AssertJ at test scope. Registrars and lifecycle modules in tests are real hand-written implementations; an end-to-end test starts a real `KekropLifecycle` with a recording module to pin the order against other modules.
