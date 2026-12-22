# `kekrop-mail-testkit`: test your outgoing mail without an SMTP server

A JUnit 5 extension for the mail your application queues with [`kekrop-mail`](../kekrop-mail/README.md). It runs
against a real test database (see [`kekrop-database-testkit`](../kekrop-database-testkit/README.md)), starts no
background sender, and hands your test a mailbox that shows what was queued and what would have been sent.

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-mail-testkit</artifactId>
  <version>${kekrop.version}</version>
  <scope>test</scope>
</dependency>
```

JUnit 5 stays yours, and the database kit needs the same extras as in its own README (a dialect module, and
Testcontainers for the container mode). All Kekrop modules must have the same version.

## The shortest working example

```java
class WelcomeMailTest {

    @RegisterExtension
    static final KekropMailExtension MAIL = KekropMailExtension.builder()
            .database(KekropDatabaseExtension.builder()
                    .jdbcUrlVariable("MYAPP_IT_JDBC_URL")
                    .databaseName("app")
                    .tableNamePrefix("app_")
                    .build())
            .build();

    @Test
    void sendsAWelcomeMail(TestMailbox mailbox) {
        // run the application code that calls KekropMail.enqueue(...)
        assertThat(mailbox.queued()).hasSize(1);   // waiting in the outbox
        mailbox.deliverAll();                      // one synchronous pass through a capturing connector
        assertThat(mailbox.delivered()).hasSize(1);
    }
}
```

* **`KekropMailExtension`** drives the database fixture itself (register only this one, on a `static`
  field), starts the mail module against each test's fresh database **without** the background sender, and
  shuts it down afterwards.
* **`TestMailbox`** has exactly three methods: `queued()` (the `PENDING` rows, in enqueue order),
  `deliverAll()` (the real sender code, once, on your thread, with a connector that sends nothing and reports
  every message sent) and `delivered()` (what that connector received). No relay failure can be simulated.
* Your own `mail.*` settings apply; only the four required SMTP / from keys get placeholders when you did not
  set them, and `mail.database` always names the fixture's database.
* The capturing connector exists only in this module; no production setting can select it.
* Run the tests of the consuming module single-forked and non-parallel, as for `kekrop-database-testkit`.

## Annotations

None.
