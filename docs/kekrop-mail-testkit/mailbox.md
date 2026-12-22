### MAIL-TESTKIT-MAILBOX-1 — The test gets a TestMailbox with queued(), deliverAll() and delivered(); every entry has recipient, subject, text, HTML and headers
- **kind:** req
- **depends:** MAIL-TESTKIT-EXTENSION-5, MAIL-OUTBOX-3

`queued()` and `delivered()` each return a list of messages; one entry carries the recipient, the subject, the text body, the HTML body (each body may be `null`) and the extra headers, as the application built them. The lists are snapshots: a list already returned does not change when the outbox or the capture changes afterwards, and a caller cannot modify it. The object is valid for the one test it was handed to.

### MAIL-TESTKIT-MAILBOX-2 — queued() returns the messages waiting in the outbox, in the order they were enqueued
- **kind:** req
- **depends:** MAIL-TESTKIT-MAILBOX-1, MAIL-OUTBOX-2, MAIL-SENDER-3, MAIL-ENQUEUE-2

`queued()` reads the outbox of the test database and returns the rows in status `PENDING`, in ascending row id, which is the order of the `enqueue` calls on one thread and the order the sender claims them (MAIL-SENDER-3). A message whose `enqueue` ran inside a rolled-back transaction is not in the list (MAIL-ENQUEUE-2); a row that has reached `SENT`, `FAILED` or `EXPIRED` is not either. An empty outbox gives an empty list, never `null`.

### MAIL-TESTKIT-MAILBOX-3 — deliverAll() runs the due queue once, synchronously, through the capturing connector, and returns with every outcome written
- **kind:** req
- **depends:** MAIL-TESTKIT-MAILBOX-1, MAIL-TESTKIT-CONNECTOR-1, MAIL-SENDER-14, MAIL-SENDER-6, MAIL-SENDER-9

`deliverAll()` calls the sender's synchronous entry point (MAIL-SENDER-14) on the calling thread, with the capturing connector. When it returns, every due row has been written back: a captured message's row is `SENT` (MAIL-SENDER-6) and no longer in `queued()`. It does not wait for a poll interval. It goes through the real sender code, so the rules of MAIL-SENDER-9 apply: a row past its `expiresAt` becomes `EXPIRED` and is not captured. Called with an empty queue it does nothing and does not throw.

### MAIL-TESTKIT-MAILBOX-4 — delivered() returns what the capturing connector received, in the order it was sent, and is empty until deliverAll() runs
- **kind:** req
- **depends:** MAIL-TESTKIT-MAILBOX-1, MAIL-TESTKIT-MAILBOX-3, MAIL-TESTKIT-CONNECTOR-1, MAIL-SENDER-11

Each message the capturing connector reported as sent appears once in `delivered()`, in the order of the batch. `delivered()` accumulates over the calls of `deliverAll()` within one test and is empty at the start of each test. A message that was only enqueued is never in it; the test must call `deliverAll()` first. The entries are the captured copies, so they are unaffected by the erasure of the stored body after `SENT` (MAIL-SENDER-11).

### MAIL-TESTKIT-MAILBOX-5 — The test object offers no way to start the background sender or to make a delivery fail
- **kind:** info
- **depends:** MAIL-TESTKIT-EXTENSION-3, MAIL-TESTKIT-CONNECTOR-3

The three methods are the whole surface. The consumer's tests exercise the application's mail logic (which message, when, with what content), not the relay; failure handling of the sender is covered by the tests of `kekrop-mail` itself.
