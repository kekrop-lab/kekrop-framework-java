# `kekrop-mail`: outgoing mail through your database transaction

`KekropMail.enqueue(message)` writes the mail into an outbox table **inside your own database transaction**. A
background sender then delivers it over SMTP, with retries and back-off. If your transaction rolls back, no mail
is sent; if the application crashes after the commit, the mail still goes out.

It needs **PostgreSQL 18** (the outbox is a table of your database) and an SMTP relay. Mail without a database is
not supported.

## Add it to your build

```xml
<properties>
  <kekrop.version>0.45.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-mail</artifactId>
    <version>${kekrop.version}</version>
  </dependency>
  <!-- The database it stores the outbox in: see kekrop-database. -->
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-database-postgres</artifactId>
    <version>${kekrop.version}</version>
  </dependency>
</dependencies>

<build>
  <plugins>
    <plugin>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-maven-plugin</artifactId>
      <version>${kekrop.version}</version>
      <executions>
        <execution>
          <goals>
            <goal>generate</goal>
          </goals>
        </execution>
        <execution>
          <id>app</id>
          <goals>
            <goal>package-app</goal>            <!-- a runnable target/app/ -->
          </goals>
          <configuration>
            <mainClass>com.example.Main</mainClass>
          </configuration>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

All Kekrop modules and the plugin must have the same version. Settings go to `kekrop.properties`; the database
settings are described in [`kekrop-database`](../kekrop-database/README.md).

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

```properties
# src/main/resources/kekrop.properties (plus the database.* keys)
mail.smtp.host=smtp.example.org
mail.smtp.port=587
mail.smtp.security=starttls
mail.smtp.username=mailer
mail.smtp.password=change-me
mail.from=noreply@example.org
```

```java
package com.example;

import org.kekrop.database.core.KekropDatabase;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.mail.KekropMail;
import org.kekrop.mail.KekropMailMessage;

public final class Main {

    public static void main(String[] args) throws InterruptedException {
        KekropLifecycleHandle handle = KekropLifecycle.start();
        Runtime.getRuntime().addShutdownHook(new Thread(handle::shutdown));   // Ctrl-C and kill stop the modules

        KekropMailMessage message = KekropMailMessage.builder()
                .to("user@example.org")
                .subject("Confirm your address")
                .text("Your code is 123456")          // text, HTML or both
                .build();                              // every check happens here

        KekropDatabase.get().transaction(() -> {
            // ... register the user ...
            KekropMail.enqueue(message);               // joins this transaction; a rollback leaves no mail
        });

        Thread.currentThread().join();   // the sender thread does not keep the process alive; a web server would
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar`. It runs until you stop it with Ctrl-C.

Starting the application (`KekropLifecycle.start`) opens the database and starts the sender thread. Keep the
password out of the file; an environment variable wins over it (`MAIL_SMTP_PASSWORD`).

**Any exception thrown inside the transaction rolls back every write it made, the queued mail included, and is
rethrown unchanged.** A registration that fails after `enqueue` therefore sends nothing, and the caller of
`transaction(...)` sees the exception itself.

**The mail is sent by a background thread, so the program must still be running.** A `main` that ends right after
`enqueue` ends the program; the message stays in the outbox and goes out at the next start. A web server keeps the
process alive; otherwise end `main` with `Thread.currentThread().join()`, as above.

**To try it on your machine without a real mail server**, run a mail catcher such as Mailpit
(`docker run -d -p 1025:1025 -p 8025:8025 axllent/mailpit`): it takes any mail on port 1025 without TLS or login, and
shows it at `http://localhost:8025`. `none` is plain SMTP; with no `mail.smtp.username` no login is attempted.

```properties
mail.smtp.host=localhost
mail.smtp.port=1025
mail.smtp.security=none
mail.from=noreply@example.org
```

## Annotations

None. The module is used through the classes `KekropMail` and `KekropMailMessage`.

## Settings

Keys in `kekrop.properties`, each also readable from the environment (`mail.smtp.host` is
`MAIL_SMTP_HOST`). `mvn kekrop:config-example` lists them all.

| Key | Default | Meaning |
|---|---|---|
| `mail.smtp.host` | required | The relay host. |
| `mail.smtp.port` | required | The relay port, 1 to 65535 (465 for `tls`, 587 for `starttls`). |
| `mail.smtp.security` | required | `none` (plain), `starttls` (upgrade; a server without it fails) or `tls` (implicit TLS). |
| `mail.smtp.username` | empty | The relay user; authentication is attempted only when it is set. |
| `mail.smtp.password` | empty | The relay password; secret, masked in the startup log. |
| `mail.smtp.timeout-seconds` | `30` | Connect, read and write timeout. |
| `mail.from` | required | The sender address of every message. |
| `mail.from-name` | empty | The sender's display name. |
| `mail.database` | `default` | The name of the `KekropDatabase` holding the outbox table. |
| `mail.max-body-size` | `1048576` | Largest body in UTF-8 bytes, text and HTML together. |
| `mail.outbox.keep-body` | `false` | Keep a body after the message is sent, failed or expired. |
| `mail.outbox.poll-interval-seconds` | `5` | Seconds the sender waits between poll cycles. |
| `mail.outbox.batch-size` | `10` | Most messages claimed in one batch. |
| `mail.outbox.lease-seconds` | `300` | How long a claimed row stays `SENDING` before another claim may take it over. |
| `mail.retry.initial-delay-seconds` | `60` | Delay after the first temporary failure of a message; doubles with each further one. It is also the pause of the whole sender after the server was unreachable (or refused the connection or the login), doubling with each failing batch in a row. |
| `mail.retry.max-delay-seconds` | `3600` | Upper bound of both delays. |

Durations are whole seconds. Startup fails, naming the key, when a required key is missing, `mail.from` is
not exactly one address, `mail.smtp.security` is unknown, a number is not a whole number in range (every
count must be at least 1) or `mail.database` names no open database. There is no key that turns sending off
or swaps the connector: SMTP is the only production transport.

## What it does not do

* One recipient per message; no CC, no BCC, no attachments.
* No other transport than SMTP, and no key that switches sending off.
* No rate limiter, and the sender never deletes a row of the outbox.
* No delivery exactly once: delivery is at least once (see below).

---

The rest of this page is reference.

## Queueing a message

An extra header is added with `.header("Resend-Idempotency-Key", id)`; any header except the structural ones
is allowed.

`build()` throws `IllegalArgumentException` for a bad recipient, an empty or over-998-character subject,
CR/LF in the subject or a header, an extra header that overrides a structural one (`From`, `To`, `Cc`,
`Bcc`, `Subject`, `Date`, `Message-ID`, `MIME-Version`, `Content-Type`, `Content-Transfer-Encoding`),
neither text nor HTML, or a body over `mail.max-body-size`. Both `build()` and `enqueue` throw
`IllegalStateException` while the mail module is not started.

## The background sender

`started()` starts one sender thread, after every module including the database is up. Each poll cycle
refreshes the outbox gauges, claims at most `mail.outbox.batch-size` due rows (`PENDING` whose next-attempt
time has come, or `SENDING` whose lease has passed) with `FOR UPDATE SKIP LOCKED`, marks them `SENDING`
with a lease of `mail.outbox.lease-seconds`, commits, and only then sends. Nothing is sent inside a database
transaction. The next cycle starts `mail.outbox.poll-interval-seconds` after the previous one ended.

Outcome of each message:

| Outcome | Row becomes | Notes |
|---|---|---|
| Accepted by the server | `SENT` | Attempt count +1. |
| Temporary failure (4xx at `RCPT TO` or `DATA`) | `PENDING` | Attempt count +1, the reply stored as last error, next attempt after the back-off. No attempt limit. |
| Permanent failure (5xx at `RCPT TO` or `DATA`, or a message that cannot be assembled) | `FAILED` | Never retried; the reason is stored as last error. |
| `expiresAt` already passed when claimed | `EXPIRED` | Never handed to the connector, first attempt or retry. A row without `expiresAt` never expires. |

**Back-off.** The delay after the k-th failure of one message is `mail.retry.initial-delay-seconds`
doubled k-1 times, capped at `mail.retry.max-delay-seconds` (with the defaults 60, 120, 240 ... 3600
seconds, then 3600 for ever).

**Body erase.** A row reaching `SENT`, `FAILED` or `EXPIRED` has its text, HTML and headers set to `null`
unless `mail.outbox.keep-body` is `true`; recipient, subject, status, timestamps and last error stay.

**Delivery is at-least-once.** A crash after sending and before the write-back leaves the row `SENDING`;
it is claimed again once its lease has passed, so a message can arrive twice. Both sends carry the same
`Message-ID`, `<kekrop-mail-ROWID@kekrop-mail.invalid>`. A write-back applies only while the row is still
`SENDING` under the lease its own claim set; otherwise it is dropped. Instants come from the JVM clock, so
clock skew between instances shifts due times by that skew. The sender has no rate limiter and never
deletes a row.

## The SMTP connector

One batch goes over a single SMTP connection (Angus Mail), opened per batch and closed after it; there is no
pool. Connect, read and write each give up after `mail.smtp.timeout-seconds`. `From` is `mail.from` (with
`mail.from-name`), the body is UTF-8, a message with both parts is `multipart/alternative` (text first,
HTML last), and extra headers are sent unchanged.

Failures are classified by the stage they happen at, not by a provider table:

* Message failure: a 4xx (temporary) or 5xx (permanent) reply at `RCPT TO` or `DATA`. The rest of the
  batch is still sent.
* Server or configuration failure: a refused or timed-out connection, a failed TLS handshake or upgrade,
  rejected authentication, a refused `MAIL FROM` (any code), a connection that breaks, or a reply at
  `RCPT TO` or `DATA` that is neither 4xx nor 5xx. The batch ends, the messages without an outcome go back
  to `PENDING` with every counter untouched (the messages are not at fault), and the whole sender pauses
  for the back-off delay of the number of consecutive failing batches. The gauges keep refreshing during
  the pause; the first poll after it claims normally, and a batch that gets through resets the count.

A provider that reports a server-wide condition (an exhausted quota, say) at `RCPT TO` or `DATA` is treated
as a message failure. The module never logs a body, the password, a recipient or a subject.

## Metrics

Recorded through `kekrop-metrics`:

| Name | Kind | Meaning |
|---|---|---|
| `mail.messages` | counter | One increment per verdict, tagged `outcome` = `sent`, `failed`, `expired` or `retry`. |
| `mail.smtp.send` | timer | Duration of each batch handed to the connector, also when it ends in a server failure. |
| `mail.outbox.pending` | gauge | Rows in `PENDING`, refreshed by each poll. |
| `mail.outbox.oldest.age` | gauge | Age in seconds of the oldest `PENDING` row, `0` when none. |
| `mail.server.up` | gauge | `1` until a batch ends in a server or configuration failure, `0` until a batch gets through. |

## Lifecycle

`init` validates the settings and starts no thread. `started()` starts the sender. `stopping()` ends it
before any module's `shutdown()`: it takes no new batch, lets the batch in flight finish, returns the
claimed rows without an outcome to `PENDING` and returns only after the thread has ended, so every write
happens while the database is still open. `ready()` is `true` while the sender thread runs; it never probes
SMTP or the database, and the relay's state is the metric `mail.server.up`, not a readiness condition. A
poll cycle that fails with a database failure or other `RuntimeException` is logged and the next cycle
runs; only a `java.lang.Error` ends the thread, after which `ready()` is `false`.

## Tests

Use [`kekrop-mail-testkit`](../kekrop-mail-testkit/README.md): it starts the module without the background
sender and gives your test a mailbox over a capturing fake connector, with no SMTP.

## The outbox table

An ordinary entity table named with your table-name prefix (for example `kekrop_mail_outbox`), with the
statuses `PENDING`, `SENDING`, `SENT`, `FAILED`, `EXPIRED` and a partial index on the next-attempt time
covering only `PENDING` rows. The module never deletes a row. A change of the table that is not
additive needs a [change-log entry](../kekrop-database/SCHEMA-CHANGES.md) on your side; additive changes
reconcile by themselves.

Because the entity registry is process-wide, the table appears in **every** named database your
application opens, not only the one `mail.database` names.
