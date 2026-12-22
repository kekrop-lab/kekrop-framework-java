### MAIL-CONFIG-1 — The settings are the mail.* keys, resolved environment first, then kekrop.properties, then the default
- **kind:** info
- **depends:** LIFECYCLE-CONFIG-1

Every mail setting is read through `KekropConfigSource` with the prefix `mail` (LIFECYCLE-CONFIG-1). There is no `mail.transport` key: SMTP is the only production connector, so a production deployment cannot be misconfigured into silently swallowing mail.

### MAIL-CONFIG-2 — The SMTP connection keys: host, port and security are required, timeout defaults to 30 s, username and password to empty
- **kind:** info
- **depends:** MAIL-CONFIG-1, MAIL-CONFIG-7, MAIL-MODULE-3, MAIL-DESCRIPTOR-2

`mail.smtp.host`, `mail.smtp.port` and `mail.smtp.security` (one of `none`, `starttls`, `tls`) are required and declare no default, so a wrong port or an unencrypted connection is never chosen silently (MAIL-MODULE-3). `mail.smtp.timeout-seconds` is an integer count of seconds with the default `30`. `mail.smtp.username` (plain) and `mail.smtp.password` (secret, MAIL-CONFIG-7) default to empty. The module only checks that the required keys are present in this version (MAIL-MODULE-3). The keys are declared now so that the descriptor is complete from the first release (MAIL-DESCRIPTOR-2).

### MAIL-CONFIG-3 — The sender identity keys are mail.from and mail.from-name
- **kind:** info
- **depends:** MAIL-CONFIG-1, MAIL-MESSAGE-1, MAIL-MODULE-3

`mail.from` is the sender address and is required (no default); it must parse strictly as exactly one address, otherwise `init` fails with a `KekropLifecycleException` naming `mail.from` without repeating the value (MAIL-MODULE-3); `mail.from-name` is the optional display name and defaults to empty. The sender address is never a property of a message; it always comes from the settings (MAIL-MESSAGE-1).

### MAIL-CONFIG-4 — mail.database names the KekropDatabase holding the outbox and defaults to default
- **kind:** req
- **depends:** MAIL-CONFIG-1, DATABASE-CORE-DATABASE-1

`mail.database` is the name under which the `KekropDatabase` is registered; its default is `default`, the default name of `KekropDatabaseConfig`.

### MAIL-CONFIG-5 — mail.max-body-size defaults to 1 MB, counts text and HTML together, and mail.outbox.keep-body defaults to false
- **kind:** req
- **depends:** MAIL-CONFIG-1, MAIL-MESSAGE-8, MAIL-OUTBOX-4

`mail.max-body-size` is an integer count of bytes with the default `1048576`; the limit applies to the text part and the HTML part together (MAIL-MESSAGE-8). `mail.outbox.keep-body` is a boolean with the default `false`; `true` keeps a message body in its outbox row after the message is `SENT`, `FAILED` or `EXPIRED` (MAIL-OUTBOX-4).

### MAIL-CONFIG-6 — Durations are integer seconds with the unit in the key name; the outbox and retry keys default to poll 5 s, batch 10, lease 300 s, retry 60 s to 3600 s
- **kind:** req
- **depends:** MAIL-CONFIG-1, MAIL-SENDER-2, MAIL-SENDER-3, MAIL-SENDER-4, MAIL-BACKOFF-1

Every duration key is an integer count of seconds with the unit in the key name, as `web.idle-timeout-seconds`; no mail key holds an ISO-8601 text. The defaults: `mail.outbox.poll-interval-seconds` `5`, `mail.outbox.batch-size` `10` (an integer count of messages), `mail.outbox.lease-seconds` `300`, `mail.retry.initial-delay-seconds` `60`, `mail.retry.max-delay-seconds` `3600`. The sender consumes them: the poll interval (MAIL-SENDER-2), the batch size (MAIL-SENDER-3), the lease (MAIL-SENDER-4) and the two retry delays (MAIL-BACKOFF-1).

### MAIL-CONFIG-7 — mail.smtp.password is the only secret key
- **kind:** req
- **depends:** MAIL-CONFIG-2, LIFECYCLE-DESCRIPTOR-1, MAVEN-PLUGIN-CONFIG-6

The descriptor flags `mail.smtp.password` `secret=true` and every other `mail.` key `secret=false`; the startup configuration log masks it and `config-example` writes it as `#mail.smtp.password=` with no value (MAVEN-PLUGIN-CONFIG-6).

### MAIL-CONFIG-8 — Integer keys must be whole numbers within range; an unknown security value or a malformed value fails init naming the key
- **kind:** req
- **depends:** MAIL-CONFIG-2, MAIL-CONFIG-6, MAIL-MODULE-3

Every integer key must be a whole number. `mail.smtp.port` must be in 1..65535; every other count (timeouts, `mail.max-body-size`, the batch size, the lease, poll and retry seconds) must be at least 1. A `mail.smtp.security` other than `none`, `starttls` or `tls`, a non-integer integer key and a non-boolean `mail.outbox.keep-body` make `init` throw a `KekropLifecycleException` whose message contains the key name.
