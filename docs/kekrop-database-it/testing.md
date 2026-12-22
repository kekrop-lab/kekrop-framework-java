### DATABASE-IT-TESTING-1 — The rig is its own test policy: only *IT suites against a real PostgreSQL, no fake and no in-memory database
- **kind:** info
- **depends:** DATABASE-IT-RUNNING-4, DATABASE-IT-SUITES-2, DATABASE-IT-SUITES-3

The module contains only test code, so its suites are the oracle: they run against a real PostgreSQL, never a fake or an in-memory database. The rig itself is proved live (DATABASE-IT-SUITES-2) and so is the published fixture (DATABASE-IT-SUITES-3).
