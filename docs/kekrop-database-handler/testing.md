### DATABASE-HANDLER-TESTING-1 — Diagnostics are tested on hand-built models and generated code through a real engine run with verified bytecode
- **kind:** info

Handler diagnostics are tested on hand-built models, and generated code through a real engine run whose bytecode is verified through the shared helper over `ClassFile.verify` before it is loaded (the project invariant). The module uses JUnit 5 and AssertJ.

### DATABASE-HANDLER-TESTING-2 — The schema-evolution code is tested against an in-memory Context double and a real engine run
- **kind:** info
- **depends:** DATABASE-HANDLER-STRUCTURE-6

Schema-evolution code is tested against an in-memory `Context` double, plus a real engine run for the generated classes, the registry round trip, `ServiceLoader` discovery, the unclean rerun and the artifact location.

### DATABASE-HANDLER-TESTING-3 — The rig-level coverage of donors, generated code and schema evolution lives in kekrop-database-e2e
- **kind:** info
- **depends:** DATABASE-HANDLER-TESTING-1

The rig-level coverage of donors, generated code and schema evolution lives in `kekrop-database-e2e`.
