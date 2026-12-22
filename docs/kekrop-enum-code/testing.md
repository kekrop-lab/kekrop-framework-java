### ENUM-CODE-TESTING-1 — The module is tested with plain JUnit 5 and AssertJ over reflection on the annotation
- **kind:** info
- **depends:** ENUM-CODE-ANNOTATION-1, ENUM-CODE-ANNOTATION-2

The annotation's target, retention and a constant's exposed value are checked reflectively; the module declares JUnit 5 and AssertJ at test scope and needs no database, server or build plugin.
