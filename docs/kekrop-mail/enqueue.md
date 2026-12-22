### MAIL-ENQUEUE-1 — KekropMail.enqueue inserts one PENDING outbox row into the database named by mail.database
- **kind:** req
- **depends:** MAIL-OUTBOX-3, MAIL-CONFIG-4

`KekropMail.enqueue(message)` inserts exactly one row in status `PENDING` (columns per MAIL-OUTBOX-3) into the outbox of the `KekropDatabase` registered under the value of `mail.database`. A `null` message is refused with a `NullPointerException`.

### MAIL-ENQUEUE-2 — Inside a db.transaction callback the insert joins that transaction; outside one it is its own insert
- **kind:** req
- **depends:** MAIL-ENQUEUE-1, DATABASE-CORE-TRANSACTION-4

Called on a thread inside `transaction(...)` of the outbox database, the insert runs on that transaction's connection: a rollback leaves no row, a commit leaves exactly one `PENDING` row. Called outside a transaction it commits on its own before returning. The transaction an enqueue joins is the application's; `enqueue` never opens a nested one.

### MAIL-ENQUEUE-3 — enqueue fails fast with an IllegalStateException while the mail module is not started
- **kind:** req
- **depends:** MAIL-ENQUEUE-1, MAIL-MODULE-2

Before the mail module's `init` has completed successfully, and after its `shutdown()`, `enqueue` throws an `IllegalStateException` and writes nothing. It never blocks waiting for the module.

### MAIL-ENQUEUE-4 — enqueue does not send and does not validate the message again
- **kind:** info
- **depends:** MAIL-ENQUEUE-1, MAIL-MESSAGE-1, MAIL-SENDER-2

Validation is `build()`'s alone (the trust boundary); a built message is immutable. Sending is the background sender's (MAIL-SENDER-2).
