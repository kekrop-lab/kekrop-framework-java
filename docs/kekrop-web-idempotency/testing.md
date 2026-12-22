### WEB-IDEMPOTENCY-TESTING-1 — Behaviour that depends on the database is tested against a real PostgreSQL through kekrop-database-testkit
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-WAIT-1

The claim, the replay, the concurrent wait on the unique index (WEB-IDEMPOTENCY-WAIT-1), the rollback and the cleanup are covered by integration tests on a real PostgreSQL provided by `kekrop-database-testkit`; the module declares JUnit 5 and AssertJ at test scope.
