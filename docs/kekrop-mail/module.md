### MAIL-MODULE-1 — The lifecycle module is a KekropModule with the id kekrop-mail that is discovered by the loader
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1, LIFECYCLE-CONFIG-1

The module implements `KekropModule`, has the id `kekrop-mail`, and declares `after()` as the database module's id `kekrop-database`, so a database that module opens is open when its `init` runs. It resolves its settings from the shared config source (prefix `mail`, LIFECYCLE-CONFIG-1).

### MAIL-MODULE-2 — init succeeds with the settings validated and from then on the module counts as started until shutdown
- **kind:** req
- **depends:** MAIL-MODULE-1, MAIL-MODULE-3, MAIL-MODULE-4, MAIL-SENDER-1

When `init` returns normally the module's settings are available to `build()` and `enqueue`; `shutdown()` ends that state. `init` starts no thread: the sender is started by `started()` and stopped by `stopping()` (MAIL-SENDER-1).

### MAIL-MODULE-3 — init fails startup naming each required key that is absent: mail.smtp.host, mail.smtp.port, mail.smtp.security or mail.from
- **kind:** req
- **depends:** MAIL-MODULE-1, MAIL-CONFIG-2, MAIL-CONFIG-3, LIFECYCLE-EXCEPTION-1

A missing or blank `mail.smtp.host`, `mail.smtp.port`, `mail.smtp.security` or `mail.from` makes `init` throw a `KekropLifecycleException` whose message contains the key name. When several are missing the message names all of them. The password is never part of any message.

### MAIL-MODULE-4 — init fails startup when mail.database names no open database
- **kind:** req
- **depends:** MAIL-MODULE-1, MAIL-CONFIG-4, LIFECYCLE-EXCEPTION-1

When no `KekropDatabase` is registered under the value of `mail.database`, `init` throws a `KekropLifecycleException` whose message contains the key `mail.database` and the database name it looked up.

### MAIL-MODULE-5 — started() runs after every module's init and stopping() ends the sender before any module's shutdown(), whatever the module order
- **kind:** req
- **depends:** MAIL-MODULE-2, LIFECYCLE-STARTUP-6, LIFECYCLE-STARTUP-22, LIFECYCLE-MODULE-9, MAIL-SENDER-1, MAIL-SENDER-12

The sender's background thread starts in `started()`, after every module including the database is up (LIFECYCLE-STARTUP-6), and ends in `stopping()` (MAIL-SENDER-12). Every module's `stopping()` returns before any module's `shutdown()` begins (LIFECYCLE-STARTUP-22), so the sender has ended, and has written every database write it owes, before the database closes. This holds for any order of the modules in the shutdown pass: it does not rest on the reverse init order or on the class-name tie-break, and the module declares no `after()` for it. `stopping()` returns only after the thread has ended (MAIL-SENDER-12).

### MAIL-MODULE-6 — ready() reports whether the sender is running, never probes SMTP and never throws
- **kind:** req
- **depends:** MAIL-MODULE-2, LIFECYCLE-MODULE-6, MAIL-SENDER-1, MAIL-METRICS-4

`ready()` is `true` from the moment `started()` has started the sender thread until `stopping()` begins or the thread has ended for any reason, and `false` at every other time, including between `init` and `started()`. It opens no network connection and reads no database: a mail outage must not take the application out of the load balancer. The relay's state is the metric `mail.server.up` (MAIL-METRICS-4), not a readiness condition. It may be called from any thread.

### MAIL-MODULE-7 — The module logs only through KekropLogger and never logs the body, the password, the recipient or the subject
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1, LOGGER-FACADE-2

Where this module logs, it uses `KekropLogger.getLogger(Class)` (FRAMEWORK-LOGGING-1) and takes no log parameter in its API. A message line carries the row id and the status, never the body, the SMTP password, the recipient address or the subject.

### MAIL-MODULE-8 — shutdown() has no sender left to stop: it is safe after stopping() and when stopping() never ran
- **kind:** req
- **depends:** MAIL-MODULE-2, MAIL-MODULE-5, MAIL-SENDER-12, LIFECYCLE-STARTUP-25, LIFECYCLE-MODULE-9

`shutdown()` stops no thread and writes no row: the sender has already been stopped by `stopping()` (MAIL-SENDER-12). Calling it after `stopping()` has returned succeeds and leaves `ready()` `false`. When `stopping()` never ran, as in the rollback after a failed `init` where `started()` never ran either (LIFECYCLE-STARTUP-25), there is no sender, and `shutdown()` still succeeds. A `stopping()` called when no sender was started does nothing and throws nothing (LIFECYCLE-MODULE-9). A repeated or overlapping `stopping()` waits for the stop in progress and returns once the sender thread has ended; a call after the thread has ended returns at once.
