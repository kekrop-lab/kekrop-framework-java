### MAIL-LOGGING-1 — The relay's availability is logged on state change only: one line when it becomes unavailable and one when it recovers
- **kind:** req
- **depends:** MAIL-METRICS-4, MAIL-CONNECTOR-12, MAIL-MODULE-7, MAIL-BACKOFF-3

The relay counts as available when the sender starts. The first batch that ends with a server or configuration failure logs one line saying the relay is unavailable and for how many seconds the sender pauses (MAIL-BACKOFF-3); further failing batches log no relay line. The first batch that ends without such a failure after that logs one line saying the relay is available again. The line carries no failure text: the connector logs the cause itself (MAIL-CONNECTOR-12), and the state in between is the metric `mail.server.up` (MAIL-METRICS-4).

### MAIL-LOGGING-2 — A message line carries the row id, the status the row moved to and the SMTP reply code of a failure
- **kind:** req
- **depends:** MAIL-SENDER-6, MAIL-SENDER-7, MAIL-SENDER-8, MAIL-SENDER-9, MAIL-CONNECTOR-12

One line is logged for each row that moves to `SENT`, `FAILED`, `EXPIRED` or back to `PENDING` for a retry. It carries the row id, the new status and, for a failure, the numeric reply code the stored last error starts with. It carries no further reply text, because a reply at `RCPT TO` or `DATA` may quote the recipient (MAIL-CONNECTOR-12); the full reply stays in the last error of the row. A failure whose text has no leading reply code logs none. Returning rows to `PENDING` at stop or after a server failure logs no message line.

### MAIL-LOGGING-3 — No sender log line contains a body, the password, a recipient address or a subject
- **kind:** req
- **depends:** MAIL-MODULE-7, MAIL-LOGGING-1, MAIL-LOGGING-2, MAIL-LOGGING-4

This holds at every level, for the sender's own lines and for the text of any exception it logs. The sender logs only through `KekropLogger` (MAIL-MODULE-7).

### MAIL-LOGGING-4 — A failed poll cycle and an ended sender thread each log one line with the class and no exception text
- **kind:** req
- **depends:** MAIL-SENDER-13, MAIL-SENDER-18, MAIL-LOGGING-3

Each cycle that ends on a database failure or any other `RuntimeException` (MAIL-SENDER-13) logs one line naming the failing step and the class of the exception. A `java.lang.Error` that ends the sender thread (MAIL-SENDER-18) logs one line naming its class. The exception text is left out because a driver message can quote statement parameters.
