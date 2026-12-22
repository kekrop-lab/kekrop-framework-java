### MAIL-CONNECTOR-1 — The SMTP connector sends a batch of messages one by one over a single connection and keeps no pool
- **kind:** req
- **depends:** MAIL-CONFIG-2, MAIL-OUTBOX-3

Given a batch of messages, the connector opens exactly one SMTP connection to `mail.smtp.host` on `mail.smtp.port`, sends the messages one after another over it, and closes it when the batch is finished or abandoned. It keeps no connection between batches and has no connection pool. The SMTP client is Angus Mail (the Jakarta Mail implementation); the module has no hand-written SMTP client.

### MAIL-CONNECTOR-2 — mail.smtp.security selects no encryption, STARTTLS or implicit TLS
- **kind:** req
- **depends:** MAIL-CONNECTOR-1, MAIL-CONFIG-2, MAIL-CONNECTOR-6

`none` sends over a plain connection. `starttls` connects in plain text and then upgrades the connection to TLS before authenticating or sending anything; a server that does not offer the upgrade is a TLS failure (MAIL-CONNECTOR-6), never a silent fall-back to plain text. `tls` opens the connection already inside TLS.

### MAIL-CONNECTOR-3 — Every network wait is bounded by mail.smtp.timeout-seconds
- **kind:** req
- **depends:** MAIL-CONNECTOR-1, MAIL-CONFIG-2, MAIL-CONNECTOR-6

Connecting, reading a reply and writing to the connection each give up after `mail.smtp.timeout-seconds`. A wait that times out is a failure at the stage in progress (MAIL-CONNECTOR-6).

### MAIL-CONNECTOR-4 — The connector authenticates with mail.smtp.username and mail.smtp.password only when a username is set
- **kind:** req
- **depends:** MAIL-CONNECTOR-1, MAIL-CONFIG-2

A non-empty `mail.smtp.username` makes the connector authenticate with it and `mail.smtp.password` before the first message. An empty username means no authentication is attempted.

### MAIL-CONNECTOR-5 — Each message gets one outcome: sent, temporary failure or permanent failure
- **kind:** req
- **depends:** MAIL-CONNECTOR-1

A message the server accepted is `sent`. A message the server refused at `RCPT TO` or `DATA` with a 4xx reply is a `temporary` failure (the caller retries it); with a 5xx reply it is a `permanent` failure. A message that cannot be assembled locally can never be sent as built and is a `permanent` failure too; its outcome text names the cause by exception class and never contains the recipient, the subject or the body. Every other failure outcome carries the server's reply text. The outcome text is what the outbox stores as the last error. A message failure does not stop the batch: the remaining messages are still sent over the same connection.

### MAIL-CONNECTOR-6 — A failure at connection, TLS, authentication or MAIL FROM is a server or configuration failure, whatever the reply code
- **kind:** req
- **depends:** MAIL-CONNECTOR-1, MAIL-CONNECTOR-5

The failure belongs to the server or the settings, not to the messages: a refused or timed-out connection, a failed TLS handshake or upgrade, a rejected authentication and a refused `MAIL FROM` (any reply code, 4xx or 5xx) all end the batch with one distinct server/configuration failure signal that carries the server's reply text or the error text. A connection that breaks or times out at any stage, with no SMTP reply to classify, is the same signal, and so is a reply at `RCPT TO` or `DATA` that is neither 4xx nor 5xx (a protocol violation is no verdict on the message).

### MAIL-CONNECTOR-7 — After a server or configuration failure the unsent messages of the batch get no outcome
- **kind:** req
- **depends:** MAIL-CONNECTOR-5, MAIL-CONNECTOR-6

Messages already sent keep the outcome `sent`. The message in flight when the failure came and every message after it get no per-message outcome, so the caller can leave their attempt counters untouched. The connection is closed.

### MAIL-CONNECTOR-8 — Only the stage and the reply class decide the outcome; the connector holds no provider-specific code table
- **kind:** info
- **depends:** MAIL-CONNECTOR-5, MAIL-CONNECTOR-6

The classification is provider-neutral, so the module works with any SMTP relay. A provider that reports a server-wide condition (an exhausted quota, say) at `RCPT TO` or `DATA` is treated as a message failure, an accepted limitation.

### MAIL-CONNECTOR-9 — The sent message carries the recipient, the subject and the text and HTML parts, with the sender taken from the settings
- **kind:** req
- **depends:** MAIL-CONNECTOR-1, MAIL-CONFIG-3, MAIL-MESSAGE-1

`From` is `mail.from`, with `mail.from-name` as its display name when that is not empty. `To` is the message's recipient and `Subject` its subject. The text part and the HTML part that the message has are sent, encoded in UTF-8; a part the message does not have is not sent.

### MAIL-CONNECTOR-10 — The Message-ID is derived from the outbox row id and is identical on every send of that row
- **kind:** req
- **depends:** MAIL-CONNECTOR-9, MAIL-OUTBOX-3, MAIL-MESSAGE-6

The connector always sets a standard `Message-ID` header (an RFC 5322 message identifier) computed from the row id alone, so a re-send of the same row carries the same identifier and two different rows carry different ones. The connector never lets the Jakarta Mail default generate it.

### MAIL-CONNECTOR-11 — Extra headers reach the wire unchanged
- **kind:** req
- **depends:** MAIL-CONNECTOR-9, MAIL-MESSAGE-1, MAIL-MESSAGE-6

Every extra header of the message is sent with its name and value as stored, and the connector adds no provider-specific header of its own.

### MAIL-CONNECTOR-12 — The connector logs only through KekropLogger and never logs a body, the password, a recipient address or a subject
- **kind:** req
- **depends:** MAIL-MODULE-7, FRAMEWORK-LOGGING-1, MAIL-CONNECTOR-1

No log line, at any level, contains the text or HTML body, `mail.smtp.password`, a recipient address or a subject, including in the text of a logged exception. A log line may carry the row id and the server's reply text, except a reply at `RCPT TO` or `DATA`, which may quote the recipient: for those stages the connector logs only the stage and the reply code, and keeps the full text in the returned failure.

### MAIL-CONNECTOR-13 — The Message-ID is `<kekrop-mail-ROWID@kekrop-mail.invalid>`
- **kind:** req
- **depends:** MAIL-CONNECTOR-10

`ROWID` is the outbox row id in decimal, and the domain part is the fixed `kekrop-mail.invalid` (the `.invalid` top-level domain of RFC 2606 can never be a real host), so the identifier depends on the row id alone: no clock, no host name, no setting. A re-send of row 42 carries `<kekrop-mail-42@kekrop-mail.invalid>` every time, and row 43 carries `<kekrop-mail-43@kekrop-mail.invalid>`.

### MAIL-CONNECTOR-14 — A message with both parts is multipart/alternative, text first and HTML last; with one part it is that single part
- **kind:** req
- **depends:** MAIL-CONNECTOR-9

A message with a text and an HTML part is sent as `multipart/alternative` with the `text/plain` part first and the `text/html` part last (the last alternative is the preferred one, RFC 2046). A message with only a text is a single `text/plain` part and with only an HTML a single `text/html` part, with no multipart wrapper. Every text part declares `charset=UTF-8`; the transfer encoding is chosen by Angus Mail per part and is always 7-bit safe. The subject is encoded as an RFC 2047 UTF-8 word when it is not ASCII.

### MAIL-CONNECTOR-15 — The connector tests drive a scripted in-process SMTP server of the module's own test code, with a self-signed test certificate
- **kind:** info
- **depends:** MAIL-CONNECTOR-1, MAIL-CONNECTOR-2, MAIL-CONNECTOR-5, MAIL-CONNECTOR-6

The test-scope SMTP server is a small socket server in the module's test sources (no extra dependency, no mock library). A script chooses the reply of each stage (greeting, `EHLO`, `AUTH`, `MAIL FROM`, `RCPT TO`, `DATA`, end of data) per mail transaction, can drop the connection or stop answering, and the server refuses a second `MAIL FROM` before the transaction ended or was reset, as a real relay does. It runs plain, with `STARTTLS`, or with implicit TLS, using a self-signed certificate for `127.0.0.1` kept as a PKCS12 test resource and used as the connector test's only trust anchor. It exists in test scope only and never ships.
