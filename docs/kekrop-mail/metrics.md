### MAIL-METRICS-1 — mail.messages counts one message verdict per increment, tagged outcome sent, failed, expired or retry
- **kind:** req
- **depends:** MAIL-SENDER-6, MAIL-SENDER-7, MAIL-SENDER-8, MAIL-SENDER-9, MAIL-SENDER-10, MAIL-SENDER-12, MAIL-METRICS-5

The counter `mail.messages` is incremented once when a message ends `SENT` (`outcome=sent`), `FAILED` (`outcome=failed`) or `EXPIRED` (`outcome=expired`), and once when a temporary failure sends it back to `PENDING` for a retry (`outcome=retry`). A server or configuration failure (MAIL-SENDER-10) and a return to `PENDING` at stop (MAIL-SENDER-12) increment nothing.

### MAIL-METRICS-2 — The timer mail.smtp.send records the duration of each connector batch call
- **kind:** req
- **depends:** MAIL-SENDER-5, MAIL-METRICS-5, METRICS-API-14

One duration is recorded for each batch handed to the connector, from the call to its return, also when the batch ends with a server or configuration failure. A claim without a row to send and a batch whose rows all expired record nothing.

### MAIL-METRICS-3 — The gauges mail.outbox.pending and mail.outbox.oldest.age are refreshed by each poll, never by a scrape
- **kind:** req
- **depends:** MAIL-SENDER-2, MAIL-METRICS-5, METRICS-API-7

Each poll reads, with one query, the number of rows in status `PENDING` (`mail.outbox.pending`) and the age in seconds of the oldest of them, counted from its creation time (`mail.outbox.oldest.age`, `0` when no row is `PENDING`), and stores both in memory. The gauge suppliers return the stored values, so a scrape queries nothing. The refresh runs on every poll, also while the sender is paused, because the age of the oldest waiting message is the alerting metric of an outage. When the refresh fails the previous values stay. Both read `0` until the first refresh.

### MAIL-METRICS-4 — The gauge mail.server.up is 1 until a batch ends with a server or configuration failure, then 0 until a batch gets through
- **kind:** req
- **depends:** MAIL-SENDER-10, MAIL-BACKOFF-3, MAIL-METRICS-5

`mail.server.up` is `1` from the start of the sender, becomes `0` when a batch ends with a server or configuration failure and becomes `1` again when a batch handed to the connector ends without one. Polls that find nothing to send do not change it, so a relay that went down stays `0` while the queue is empty until the next message passes.

### MAIL-METRICS-5 — The sender records every metric through KekropMetrics and no Micrometer type appears in the module
- **kind:** info
- **depends:** METRICS-API-1, MAIL-STRUCTURE-2

The metrics use the module's dependency on `kekrop-metrics` (MAIL-STRUCTURE-2). The metric names above are the contract an operator alerts on.
