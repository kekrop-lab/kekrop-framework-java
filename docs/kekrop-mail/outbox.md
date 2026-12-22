### MAIL-OUTBOX-1 — The outbox is an ordinary @Table entity of kekrop-mail, reconciled through registrar discovery, and the module writes it in the database named by mail.database
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-18, MAIL-STRUCTURE-1

The outbox entity lives in `kekrop-mail`, and the database codegen processes it when the module is built. Its registrar is found across jars, so with `kekrop-mail` on the class path the table exists in the database named by `mail.database` after `KekropDatabase.open(...)` (DATABASE-E2E-CROSS-18); the registry also creates it in other named databases. The table name carries the application's table-name prefix, for example `kekrop_mail_outbox`.

### MAIL-OUTBOX-2 — A row has exactly one of the statuses PENDING, SENDING, SENT, FAILED and EXPIRED
- **kind:** req
- **depends:** MAIL-OUTBOX-1

`PENDING`: waiting, with a next-attempt time. `SENDING`: claimed by a sender, with a lease expiry. `SENT`, `FAILED` and `EXPIRED` are terminal. The status is a closed enumeration of exactly these five values; a new row is written as `PENDING`.

### MAIL-OUTBOX-3 — A row carries the message, the schedule and the delivery bookkeeping
- **kind:** req
- **depends:** MAIL-OUTBOX-2

Columns: the row id; the status; the recipient; the subject; the text body and the HTML body (both nullable); the extra headers; `expiresAt` (nullable); the next-attempt time; the lease expiry (nullable, set only while `SENDING`); the attempt count (starts at 0); the last error (nullable); the creation and last-update timestamps. A row written by `enqueue` has the next-attempt time set to the moment of the insert, a lease expiry of `null`, an attempt count of 0 and no error.

### MAIL-OUTBOX-4 — The body is erased after SENT, FAILED or EXPIRED unless mail.outbox.keep-body is true
- **kind:** info
- **depends:** MAIL-OUTBOX-3, MAIL-CONFIG-5, MAIL-SENDER-11

The body carries tokens in plain text and personal data, so the sender erases it once a row is terminal (MAIL-SENDER-11); recipient, subject, status, attempt count, timestamps and last error stay. With `mail.outbox.keep-body=true` the body stays.

### MAIL-OUTBOX-5 — A partial index on the next-attempt time covers only the rows waiting to be sent
- **kind:** req
- **depends:** MAIL-OUTBOX-3, DATABASE-ANNOTATION-6, DATABASE-ANNOTATION-13

The entity declares one `@Index` whose `columns` is the next-attempt time and whose `where` predicate selects only the rows in status `PENDING`. After reconciliation PostgreSQL holds an index on the outbox table with exactly that predicate. The `where` text is PostgreSQL SQL; only PostgreSQL is supported.

### MAIL-OUTBOX-6 — The module deletes no row; the history stays until the application deletes it
- **kind:** info
- **depends:** MAIL-OUTBOX-2

There is no automatic cleanup of the outbox. The application deletes rows when it wants.

### MAIL-OUTBOX-7 — An incompatible change of the outbox table in a later module version needs a migration on the application's side
- **kind:** info
- **depends:** MAIL-OUTBOX-1

Additive changes reconcile by themselves; the table belongs to the application's database, and the module does not migrate it.

### MAIL-OUTBOX-8 — The headers column is TEXT with one Base64 line per header, and null when there are no headers
- **kind:** req
- **depends:** MAIL-OUTBOX-3, MAIL-OUTBOX-4

The `headers` column is `TEXT`. Each header is one line: the Base64 of the UTF-8 name, one space, the Base64 of the UTF-8 value; lines are separated by a line feed (U+000A). A message without extra headers is stored as `null`. Decoding returns the headers in the stored order. The encoder and decoder (`MailHeaders`) are an internal class of the module, not public API; the column format is what a sender or an application reading the table relies on.

### MAIL-OUTBOX-9 — The outbox table appears in every named database the application opens; the module writes only to the one mail.database names
- **kind:** req
- **depends:** MAIL-OUTBOX-1, DATABASE-E2E-CROSS-18

The entity registry is process-wide, so every named database the application opens gets the outbox table (with the application's table-name prefix), not only the database named by `mail.database`. The module inserts rows only into the database named by `mail.database`; the tables in the other databases stay empty.
