### MAIL-MESSAGE-1 — A message is built with a builder and carries one recipient, a subject, text, HTML, extra headers and an optional expiry
- **kind:** req
- **depends:** MAIL-CONFIG-3

The builder takes the recipient address, the subject, the plain text, the HTML, extra headers (name and value pairs) and an optional `expiresAt`. The sender address is not a field of the message; it comes from the settings. `build()` returns an immutable message; later changes to the builder do not alter a message already built. The builder is not thread-safe. A second header with the same name, ignoring case, replaces the first (the later spelling and position win); the message keeps one value per name.

### MAIL-MESSAGE-2 — Text only, HTML only and both are accepted shapes, and at least one of them is required
- **kind:** req
- **depends:** MAIL-MESSAGE-1

`build()` accepts a message with a text and no HTML, with an HTML and no text, and with both; the choice is the consumer's. It rejects a message with neither, with an `IllegalArgumentException`. A blank text or HTML counts as absent.

### MAIL-MESSAGE-3 — build() rejects a missing or malformed recipient address
- **kind:** req
- **depends:** MAIL-MESSAGE-1

A recipient that is `null`, blank, or not accepted by strict Jakarta Mail address parsing (`InternetAddress` strict mode), or that parses to more than one address, fails `build()` with an `IllegalArgumentException` naming the recipient as the problem. The message of the exception never repeats the address.

### MAIL-MESSAGE-4 — build() rejects an empty subject and a subject longer than 998 characters
- **kind:** req
- **depends:** MAIL-MESSAGE-1

A `null` or empty subject, and a subject of more than 998 characters, fail `build()` with an `IllegalArgumentException`. A subject of exactly 998 characters is accepted.

### MAIL-MESSAGE-5 — build() rejects a CR or LF in the subject or in any extra header name or value, and an invalid header name
- **kind:** req
- **depends:** MAIL-MESSAGE-1

A carriage return or a line feed in the subject, in a header name or in a header value fails `build()` with an `IllegalArgumentException` naming the offending part (header injection). A header with a blank name or a `null` value is rejected the same way. A header name with a character outside printable ASCII 33..126, or containing `:`, fails `build()` with an `IllegalArgumentException` naming the header.

### MAIL-MESSAGE-6 — build() rejects an extra header that overrides a structural one
- **kind:** req
- **depends:** MAIL-MESSAGE-1

A header named, ignoring case, `From`, `To`, `Cc`, `Bcc`, `Subject`, `Date`, `Message-ID`, `MIME-Version`, `Content-Type` or `Content-Transfer-Encoding` fails `build()` with an `IllegalArgumentException` naming the header. Any other header, including a provider-specific one such as an idempotency key, is accepted: the module knows no provider.

### MAIL-MESSAGE-7 — A message without expiresAt never expires
- **kind:** info
- **depends:** MAIL-MESSAGE-1, MAIL-OUTBOX-3, MAIL-SENDER-9

`expiresAt` is a point in time and optional. The builder only stores the value (MAIL-OUTBOX-3); the sender enforces the expiry (MAIL-SENDER-9).

### MAIL-MESSAGE-8 — build() rejects a body larger than mail.max-body-size, counted over text and HTML together in UTF-8 bytes
- **kind:** req
- **depends:** MAIL-MESSAGE-1, MAIL-CONFIG-5, MAIL-ENQUEUE-3

The sum of the UTF-8 byte lengths of the text and the HTML above the configured `mail.max-body-size` fails `build()` with an `IllegalArgumentException`; a sum equal to the limit is accepted. The limit is read from the started module's settings, so `build()` fails fast with an `IllegalStateException` while the mail module is not started (MAIL-ENQUEUE-3).

### MAIL-MESSAGE-9 — This version sends to exactly one recipient, with no CC, no BCC and no attachments
- **kind:** info
- **depends:** MAIL-MESSAGE-1

The limitation is explicit: the builder has no method for a second recipient, a copy, a blind copy or an attachment. New capabilities arrive later as new builder methods without breaking existing callers.
