### MAIL-SENDER-1 — started() starts the sender on one virtual thread and stopping() ends it
- **kind:** req
- **depends:** MAIL-MODULE-2, LIFECYCLE-STARTUP-6, MAIL-SENDER-2, MAIL-SENDER-12

`started()` starts one virtual thread that runs the poll cycle (MAIL-SENDER-2) over and over. `init` starts nothing, so every module including the database is up when the first cycle runs (LIFECYCLE-STARTUP-6). `stopping()` stops that thread as MAIL-SENDER-12 says and returns only after the thread has ended.

### MAIL-SENDER-2 — The sender runs one poll cycle, then waits mail.outbox.poll-interval-seconds
- **kind:** req
- **depends:** MAIL-SENDER-1, MAIL-CONFIG-6, MAIL-SENDER-3, MAIL-SENDER-4, MAIL-SENDER-5, MAIL-SENDER-6, MAIL-SENDER-10, MAIL-METRICS-3, MAIL-BACKOFF-3

A cycle refreshes the outbox gauges (MAIL-METRICS-3), claims at most one batch (MAIL-SENDER-3, MAIL-SENDER-4), sends it (MAIL-SENDER-5) and writes every outcome back (MAIL-SENDER-6 to MAIL-SENDER-10). The next cycle starts `mail.outbox.poll-interval-seconds` (default 5) after the previous one ended, also when the claim found no row; the first cycle starts when the thread starts. While the whole sender is paused (MAIL-BACKOFF-3) a cycle only refreshes the gauges.

### MAIL-SENDER-3 — A claim selects at most mail.outbox.batch-size due rows with FOR UPDATE SKIP LOCKED through the raw lane
- **kind:** req
- **depends:** MAIL-OUTBOX-2, MAIL-OUTBOX-3, MAIL-CONFIG-6, DATABASE-CORE-RAW-1, DATABASE-CORE-RAW-16

A row is due when it is `PENDING` and its next-attempt time has come, or `SENDING` and its lease expiry has passed. The claim reads the due rows in ascending row id order, at most `mail.outbox.batch-size` of them (default 10), with `SELECT ... FOR UPDATE SKIP LOCKED` run through the raw lane inside the claim transaction. Two claimers running at the same moment therefore never take the same row, and a row locked by another claimer is skipped, never waited for. The statement is PostgreSQL SQL; only PostgreSQL is supported.

### MAIL-SENDER-4 — The claim moves its rows to SENDING with a lease of mail.outbox.lease-seconds and commits before anything is sent
- **kind:** req
- **depends:** MAIL-SENDER-3, DATABASE-CORE-TRANSACTION-4, MAIL-CONFIG-6, MAIL-SENDER-15

In the same short transaction as the select each selected row gets the status `SENDING` and a lease expiry of now plus `mail.outbox.lease-seconds` (default 300); its attempt count, next-attempt time and last error are untouched. The transaction commits before the connector is called. A row whose sender crashed stays `SENDING` and is claimed again once its lease has passed (MAIL-SENDER-15).

### MAIL-SENDER-5 — Messages are sent outside any database transaction
- **kind:** req
- **depends:** MAIL-SENDER-4, MAIL-CONNECTOR-1

While the connector runs (MAIL-CONNECTOR-1) the sender holds no database transaction, no database connection and no row lock; the outcomes are written back in short transactions after the connector has returned. A slow or hung relay therefore blocks no database work and no other claimer.

### MAIL-SENDER-6 — A message the server accepted moves to SENT
- **kind:** req
- **depends:** MAIL-CONNECTOR-5, MAIL-SENDER-4, MAIL-SENDER-11

For the outcome `sent` (MAIL-CONNECTOR-5) the row gets the status `SENT`, a lease expiry of `null` and an attempt count increased by 1; the last error stays as it was. Its body is erased unless `mail.outbox.keep-body` is true (MAIL-SENDER-11).

### MAIL-SENDER-7 — A temporary message failure moves the row back to PENDING with the reply as last error, its attempt count increased and its own next-attempt time
- **kind:** req
- **depends:** MAIL-CONNECTOR-5, MAIL-SENDER-4, MAIL-BACKOFF-2, MAIL-SENDER-9

For the outcome `temporary` (MAIL-CONNECTOR-5) the row gets the status `PENDING`, a lease expiry of `null`, an attempt count increased by 1, the server's reply text as last error and a next-attempt time of the failure time plus the delay of its new attempt count (MAIL-BACKOFF-2). The body is kept. The message is retried without an attempt limit; only its `expiresAt` ends it (MAIL-SENDER-9). The other messages of the batch are not affected.

### MAIL-SENDER-8 — A permanent message failure moves the row to FAILED with the reply as last error
- **kind:** req
- **depends:** MAIL-CONNECTOR-5, MAIL-SENDER-4, MAIL-SENDER-11

For the outcome `permanent` (MAIL-CONNECTOR-5) the row gets the status `FAILED`, a lease expiry of `null`, an attempt count increased by 1 and the outcome text as last error. The row is never retried. Its body is erased unless `mail.outbox.keep-body` is true (MAIL-SENDER-11).

### MAIL-SENDER-9 — A message past its expiresAt moves to EXPIRED and is never handed to the connector
- **kind:** req
- **depends:** MAIL-SENDER-4, MAIL-OUTBOX-3, MAIL-SENDER-11

After the claim and before the batch is handed to the connector, every claimed row whose `expiresAt` is earlier than now gets the status `EXPIRED` and a lease expiry of `null`, and is left out of the batch; its attempt count and last error are untouched. This holds for a first attempt and for a retry alike. A row without `expiresAt` never expires. The body is erased unless `mail.outbox.keep-body` is true (MAIL-SENDER-11).

### MAIL-SENDER-10 — After a server or configuration failure the claimed rows without an outcome go back to PENDING with every counter untouched and the whole sender pauses
- **kind:** req
- **depends:** MAIL-CONNECTOR-6, MAIL-CONNECTOR-7, MAIL-SENDER-4, MAIL-SENDER-6, MAIL-SENDER-8, MAIL-BACKOFF-3

For the rows of the batch that got no outcome (MAIL-CONNECTOR-7) the status goes back to `PENDING` and the lease expiry to `null`; attempt count, next-attempt time and last error stay as they were, because the messages are not at fault. Rows that got an outcome before the failure keep it (MAIL-SENDER-6 to MAIL-SENDER-8). The sender pauses as MAIL-BACKOFF-3 says.

### MAIL-SENDER-11 — A row reaching SENT, FAILED or EXPIRED has its text, HTML and headers erased unless mail.outbox.keep-body is true
- **kind:** req
- **depends:** MAIL-OUTBOX-3, MAIL-OUTBOX-4, MAIL-OUTBOX-8, MAIL-CONFIG-5

In the same write that sets the terminal status the text body, the HTML body and the headers columns are set to `null`; recipient, subject, status, attempt count, timestamps and last error stay. With `mail.outbox.keep-body=true` the three columns are written back unchanged. A row going back to `PENDING` (retry, server failure, stop) is never erased.

### MAIL-SENDER-12 — Stopping takes no new batch, lets the batch in flight finish and returns the claimed rows without an outcome to PENDING
- **kind:** req
- **depends:** MAIL-SENDER-1, MAIL-SENDER-4, MAIL-MODULE-5

From the moment `stopping()` begins the sender claims no new batch and ends any wait (poll interval or pause) at once. A batch already handed to the connector finishes and its outcomes are written back. Every row this sender claimed that has no outcome is returned to `PENDING` with a lease expiry of `null`, and its attempt count, next-attempt time and last error untouched. `stopping()` returns only after that is done and the sender thread has ended: an interrupt of the calling thread does not shorten the wait, and the caller's interrupt status is restored on return; every database write happens while the database is still open, because no module's `shutdown()` has begun (MAIL-MODULE-5).

### MAIL-SENDER-13 — A poll cycle that fails with a database failure or any other RuntimeException does not stop the sender and returns its claimed rows to PENDING
- **kind:** req
- **depends:** MAIL-SENDER-2, MAIL-SENDER-4, MAIL-SENDER-15, MAIL-SENDER-17, MAIL-LOGGING-4

When the gauge refresh, the claim, the send or the write-back throws a database failure or any other `RuntimeException`, that cycle ends, one line is logged (MAIL-LOGGING-4) and the next cycle starts after the usual poll interval. The rows this cycle claimed and that have no outcome are returned to `PENDING` with attempt count, next-attempt time and last error untouched, fenced by the lease as MAIL-SENDER-17 says; the return is best effort, and a row it could not reach stays `SENDING` and becomes claimable again when its lease has passed (MAIL-SENDER-15). The failure changes no attempt count, moves no metric and does not start the pause of the whole sender.

### MAIL-SENDER-18 — Only a java.lang.Error ends the sender thread; the sender is then not ready and its SENDING rows are claimable after their leases
- **kind:** req
- **depends:** MAIL-SENDER-1, MAIL-SENDER-13, MAIL-SENDER-15, MAIL-MODULE-6, MAIL-LOGGING-4

A `java.lang.Error` thrown in the poll loop ends the sender thread: one line naming the class of the error and no error text is logged (MAIL-LOGGING-4), `ready()` becomes `false` (MAIL-MODULE-6) and the sender is not restarted. Rows still `SENDING` become claimable again when their leases have passed (MAIL-SENDER-15), by this process's next start or by another claimer.

### MAIL-SENDER-14 — A synchronous entry point runs the due queue once on the calling thread for the test kit; it is not consumer-facing API
- **kind:** req
- **depends:** MAIL-SENDER-3, MAIL-SENDER-4, MAIL-SENDER-5, MAIL-SENDER-6, MAIL-SENDER-9, MAIL-SENDER-10, MAIL-SENDER-11, MAIL-CONFIG-1

The module has one method that runs one pass on the calling thread: it repeats claim, send and write-back until a claim finds no due row or a batch ends with a server or configuration failure, then returns with every outcome written. Rows that are not yet due are left alone. The pass does not wait for the poll interval or for the pause of the whole sender, and neither starts nor stops the background thread. It sends through a connector that tests can replace with a fake; production wiring offers no such choice (MAIL-CONFIG-1).

### MAIL-SENDER-15 — Delivery is at-least-once: a crash after sending and before the write-back can send a message twice with the same Message-ID
- **kind:** info
- **depends:** MAIL-SENDER-4, MAIL-CONNECTOR-13

A row left `SENDING` by a crash is claimed again after its lease has passed, so the message may reach the recipient twice; a rare duplicate is accepted as better than a lost message. Both sends carry the same `Message-ID` (MAIL-CONNECTOR-13). The sender has no rate limiter: a provider's "too many" answer is a temporary failure and is retried, and the sender never deletes a row.

### MAIL-SENDER-16 — Every instant the sender compares or writes comes from the clock of its own JVM
- **kind:** info
- **depends:** MAIL-SENDER-4, MAIL-OUTBOX-3

`enqueue` stamps the next-attempt time with the JVM clock and the sender stamps leases, retry times and the expiry check the same way, passing instants as bind parameters. The rows are not compared against the database server's clock, so skew between application instances shifts due times and lease expiry by that skew.

### MAIL-SENDER-17 — A write-back applies only while the row is still SENDING under the lease this claim set; otherwise the outcome is dropped
- **kind:** req
- **depends:** MAIL-SENDER-4, MAIL-SENDER-6, MAIL-SENDER-7, MAIL-SENDER-8, MAIL-SENDER-9, MAIL-SENDER-10, MAIL-SENDER-12, MAIL-SENDER-15, MAIL-LOGGING-3

Every write that follows a claim (an outcome, the expiry, the return to `PENDING` after a server failure or at stop) changes the row only when its status is still `SENDING` and its lease expiry still equals the value this claim wrote (MAIL-SENDER-4). When the condition fails, because another claimer took the row over after the lease had passed (MAIL-SENDER-15), nothing is written for that row: its outcome is dropped, no counter or metric moves for it, and the row stays as the other claimer left it. One line naming only the row id is logged (MAIL-LOGGING-3). The rest of the batch is written as usual.
