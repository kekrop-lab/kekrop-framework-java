### MAIL-E2E-DELIVERY-1 — A message enqueued inside a committed transaction arrives in Mailpit with the recipient, subject, both parts, the configured sender, the outbox-derived Message-ID and a consumer extra header
- **kind:** req
- **depends:** MAIL-E2E-MECHANISM-4, MAIL-ENQUEUE-2, MAIL-CONNECTOR-9, MAIL-CONNECTOR-10, MAIL-CONNECTOR-11, MAIL-CONNECTOR-13, MAIL-CONNECTOR-14

The application enqueues a message with a text part, an HTML part and one extra header inside a `db.transaction(...)` callback that commits. The message reaches Mailpit, whose HTTP API shows the recipient and the subject of the message, a text part and an HTML part equal to the enqueued ones, `From` equal to `mail.from` with `mail.from-name` as its display name, the `Message-ID` computed from the outbox row id (MAIL-CONNECTOR-13) and the extra header with its enqueued value.

### MAIL-E2E-DELIVERY-2 — A message enqueued inside a rolled-back transaction never arrives and leaves no outbox row
- **kind:** req
- **depends:** MAIL-E2E-MECHANISM-4, MAIL-ENQUEUE-2

The application enqueues a message inside a `db.transaction(...)` callback that is rolled back, and then enqueues a second message in its own committed insert. After the second message has arrived in Mailpit, Mailpit holds no message for the rolled-back one and the outbox table holds no row for it. The check that follows the arrival of the later message makes the absence a result of the sender having run, not of the sender not having run yet.

### MAIL-E2E-DELIVERY-3 — The outbox table exists under the application's prefix, and a delivered row ends SENT with its body erased
- **kind:** req
- **depends:** MAIL-E2E-MECHANISM-4, MAIL-E2E-DELIVERY-1, MAIL-OUTBOX-1, MAIL-OUTBOX-4, MAIL-SENDER-6, MAIL-SENDER-11, MAIL-CONFIG-5

In the real PostgreSQL the outbox table is found under the table-name prefix of the application (MAIL-OUTBOX-1), which is `e2e_` in the sandbox, so the table is `e2e_mail_outbox` and no other table ends in `mail_outbox`. After the message of MAIL-E2E-DELIVERY-1 has arrived, its row has the status `SENT`, and its text, HTML and extra headers are erased (`mail.outbox.keep-body` is `false`) while its recipient and subject stay. All of it is read from the table.

### MAIL-E2E-DELIVERY-4 — With the relay unreachable at application start, messages stay PENDING with their counters untouched and are delivered once the relay is reachable, without a restart
- **kind:** req
- **depends:** MAIL-E2E-MECHANISM-4, MAIL-SENDER-10, MAIL-BACKOFF-3, MAIL-METRICS-4

The relay address is a free loopback port that the rig reserves and releases, so nothing listens on it when the application starts, and `mail.smtp.host` and `mail.smtp.port` point at it. A message is enqueued. The metric `mail.server.up` reads 0 (MAIL-METRICS-4), the row is `PENDING` with an attempt count of 0, and Mailpit holds no message. The rig then starts a plain byte relay on that same port towards the real Mailpit, so the SMTP conversation is still held with the real Mailpit. The same running application, never restarted, then delivers the message to Mailpit, the row ends `SENT` with an attempt count of 1, and `mail.server.up` reads 1 again.

### MAIL-E2E-DELIVERY-5 — The application's kekrop.properties.example lists every mail key with mail.smtp.password empty
- **kind:** req
- **depends:** MAIL-E2E-MECHANISM-3, MAIL-DESCRIPTOR-2, MAIL-DESCRIPTOR-3

The `kekrop.properties.example` that the build of the sandbox produces has an entry for each of the sixteen keys of MAIL-DESCRIPTOR-2, and the entry of `mail.smtp.password` is `#mail.smtp.password=` with nothing after the `=`.
