### DATABASE-TESTKIT-TESTING-1 — The unit tests cover everything decided before a connection is attempted and need no database and no Docker
- **kind:** info

The module's own unit tests cover everything decided before a connection is attempted and need no database and no Docker daemon.

### DATABASE-TESTKIT-TESTING-4 — No committed test in this module starts a real container, and the container path is exercised by the kekrop-database-it local run
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-1, DATABASE-IT-RUNNING-3

A test needing a Docker daemon is red wherever there is none, including this project's CI (docker-out-of-docker, no direct socket), and a red-or-skipped gate is the false negative the module refuses to ship. The container path is exercised by the everyday local run of `kekrop-database-it` (DATABASE-IT-RUNNING-3).

### DATABASE-TESTKIT-TESTING-5 — The extension lifecycle needs a live PostgreSQL and is exercised by kekrop-database-it
- **kind:** info
- **depends:** DATABASE-IT-SUITES-3

The real JUnit lifecycle of the extension needs a live PostgreSQL and is exercised by `kekrop-database-it`, which makes the repository the published artifact's own first consumer (DATABASE-IT-SUITES-3).
