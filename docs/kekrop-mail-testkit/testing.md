### MAIL-TESTKIT-TESTING-1 — The module's own tests are written the way a consumer would use the kit, against the real test database
- **kind:** info
- **depends:** MAIL-TESTKIT-EXTENSION-1, DATABASE-TESTKIT-MODES-10

The tests register the extension on a `static` field and take a `TestMailbox` parameter, with a database from the database test kit: enqueue, then `queued()` shows the message; `deliverAll()`, then `delivered()` shows it and the outbox row is `SENT`; a rolled-back enqueue shows nothing; with no `deliverAll()` nothing is delivered however long the test waits. An unreachable database fails the test; there is no in-memory substitute.
