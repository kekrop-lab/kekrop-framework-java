# `kekrop-database-testkit`: a clean PostgreSQL for your tests

A JUnit 5 extension that gives each of your tests an empty schema and an open `KekropDatabase`, as a test
parameter. The database is either one you name (an environment variable) or a PostgreSQL container the testkit
starts for you with Testcontainers. It is test-only: it never goes on an application's runtime classpath.

## Add it to your build

```xml
<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-database-testkit</artifactId>
    <version>${kekrop.version}</version>
    <scope>test</scope>
  </dependency>
  <!-- Only for the container mode: the testkit starts PostgreSQL itself. -->
  <dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>postgresql</artifactId>
    <version>1.21.4</version>
    <scope>test</scope>
  </dependency>
  <!-- Yours: JUnit 5, and your database dialect (kekrop-database-postgres) as for the application. -->
</dependencies>
```

Docker must be running for the container mode. All Kekrop modules must have the same version.

## The shortest working example

```java
class BookTest {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
            .jdbcUrlVariable("BOOKS_IT_JDBC_URL")    // used when set; otherwise a container is started
            .databaseName("books")
            .tableNamePrefix("kekrop_")
            .build();

    @Test
    void savesABook(KekropDatabase database) {
        Book book = new Book("Dune");
        book.save();
        assertEquals("Dune", database.table(Book.class).get(book.id()).orElseThrow().title());
    }
}
```

The field must be `static`. Before each test the `public` schema is empty again and a fresh `KekropDatabase` is open;
afterwards it is closed. Run the tests of the module single-forked and not in parallel, because every test shares
one physical database.

## Annotations

None. The module is used through the classes below.

## The classes

* **`KekropDatabaseExtension`** (package `org.kekrop.database.testkit`) — the JUnit 5 fixture. Resets the
  `public` schema (built once per JVM, then only its data emptied) and opens a `KekropDatabase` before each
  test, resolves it as a test parameter, closes it afterwards. The **logical database name and the table-name prefix are parameters**, not constants.
* **`EnvironmentDatabaseProvider`** — connection settings resolved from environment variables **you**
  name, with **your** defaults. The testkit imposes no variable naming of its own.
* **`TestcontainersDatabaseProvider`** — the testkit starts a pinned PostgreSQL container itself, when you
  named no database and Testcontainers is on your test classpath. Optional: if you do not want it, you do
  not get it, and this mode is simply unavailable.
* **`TestDatabaseProvider`** / **`TestDatabaseProviderSelector`** / **`TestDatabaseMode`** — the mode seam:
  candidates are tried in a fixed order and the first available one serves. An explicitly named database
  always wins; `TestDatabaseMode` is the manual override for the rare run where that rule is wrong.
* **`SchemaReset`** — `DROP SCHEMA IF EXISTS public CASCADE` + `CREATE SCHEMA public`, as two separate
  statements, for a test that wants the reset without the whole fixture.
* **`ConnectionSettings`** / **`KekropTestkitException`** — the value carrier (password masked in
  `toString()`) and the module's own unchecked failure type: a misconfigured rig, never a database error.

**What it brings to your test classpath.** `kekrop-database-core` with its own closure (`kekrop-database`,
`kekrop-paging`, `kekrop-lifecycle`, `kekrop-logger`, `kekrop-metrics`; `mvn dependency:tree` shows it). It brings
no JUnit and no JDBC driver, because those are yours: the JUnit API is `provided`, and your dialect module
(`kekrop-database-postgres`) carries the driver. Testcontainers is `provided` too, so it is not inherited: add
`org.testcontainers:postgresql` yourself, with a version of your choice, if you want the container mode.

---

## Table of contents

1. [A working test](#1-a-working-test)
2. [The environment variables are yours](#2-the-environment-variables-are-yours)
3. [Or let the testkit start the database itself](#3-or-let-the-testkit-start-the-database-itself)
4. [Where the database is resolvable, and where it is not](#4-where-the-database-is-resolvable-and-where-it-is-not)
5. [When no database can be found](#5-when-no-database-can-be-found)
6. [What the testkit does not do](#6-what-the-testkit-does-not-do)

---

## 1. A working test

Register the fixture as a **`static`** field with `@RegisterExtension`, then take a `KekropDatabase`
parameter on any test method:

```java
package com.example.orders;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

class OrderRepositoryIT {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
            .jdbcUrlVariable("MYAPP_IT_JDBC_URL")
            .jdbcUrlDefault("jdbc:postgresql://localhost:5432/myapp_it")
            .userVariable("MYAPP_IT_DB_USER").userDefault("myapp_it")
            .passwordVariable("MYAPP_IT_DB_PASSWORD").passwordDefault("myapp_it")
            .databaseName("orders")
            .tableNamePrefix("orders_")
            .build();

    @Test
    void persistsAnOrder(KekropDatabase database) {
        // the schema is empty, the database is open, and both are torn down afterwards
    }
}
```

**The field must be `static`.** A non-static `@RegisterExtension` field receives only the per-test
callbacks, so the provider is never selected; the extension says exactly that instead of failing with a
null dereference. `@ExtendWith(KekropDatabaseExtension.class)` is deliberately not supported either — it
constructs the extension with no arguments, which is only possible if the database name, the table prefix
and the variable names are constants, and being constants is the problem this module exists to remove.

**Per class**, the provider is acquired once and released when the class is done. **Per test**, the
`public` schema is brought to an empty state and a fresh `KekropDatabase` is opened, then closed. The
fixture keeps, for the whole JVM, the schema fingerprint of the last full build per JDBC URL, database name
and table-name prefix. Before each test it takes the fingerprint again: equal, only the data is emptied (one
`TRUNCATE ... RESTART IDENTITY CASCADE` over every `public` table except the change-log history table);
different, or the first test of that key in the JVM, the whole schema is dropped and built again. So a test
that changes the schema (within the fingerprint's scope: tables, columns, constraints, indexes, types,
function signatures, triggers) leaves the next test on a rebuilt schema, while a change outside that scope,
such as the body of a function or the definition behind a view, is not detected. A failed fingerprint read
or data reset fails the test, never falling back to a rebuild. Keep the consuming module's
surefire/failsafe single-forked and non-parallel: every test sharing one fixture shares one physical
database and its schema.

**One fixture per test class.** Two on the same class do not work, and the reasons are structural rather
than defects waiting to be fixed:

* both fixtures are JUnit `ParameterResolver`s answering on the parameter's *type*, so a
  `KekropDatabase` parameter has two claimants and JUnit refuses outright — `Discovered multiple
  competing ParameterResolvers` — giving you a database from neither;
* each fixture's per-test reset covers the whole `public` schema (the full path is `DROP SCHEMA IF EXISTS
  public CASCADE`, the data reset truncates every `public` table), and JUnit runs callbacks in
  registration order, so the second fixture's reset destroys the tables or rows the first fixture's open
  had just created, with the first still believing they exist. `tableNamePrefix` cannot separate them —
  the reset takes the whole schema, not a prefix.

Two logical databases inside one test class would therefore need two **physical** databases, which is
not supported. `databaseName` and `tableNamePrefix` are parameters so that **different test classes and
different modules** can differ from one another — that is the case they exist for.

## 2. The environment variables are yours

There is no `KEKROP_*` variable to adopt. Each value is a variable **name you choose**, paired with a
**default you choose** for when it is unset:

| Builder setting | What it names |
|---|---|
| `jdbcUrlVariable` / `jdbcUrlDefault` | the JDBC URL — the only value that decides whether a database was named at all |
| `userVariable` / `userDefault` | the database user (optional: credentials may live in the URL, or the setup may use trust auth) |
| `passwordVariable` / `passwordDefault` | the password |
| `databaseName` | the registry name the `KekropDatabase` opens under |
| `tableNamePrefix` | the runtime table-name prefix |
| `environment` | where variables are read from; defaults to the process environment |

Typical use: the defaults point at your local development recipe, so a developer needs no environment at
all, and CI overrides the variables to reach its own service container — the test code is identical in
both.

Two rules worth knowing before they surprise you: **a blank value is treated as unset**, on the
environment variable and on the default alike (a declared-but-empty CI variable is the common shape of
this mistake); and **a default with no variable beside it is refused at `build()`**, because it could
never be overridden and is therefore a mistake rather than a deliberate constant.

`environment(...)` takes a plain `name -> value` lookup, so a project that keeps its settings in a
properties file or a build parameter supplies them programmatically rather than exporting variables just
to read them back.

## 3. Or let the testkit start the database itself

Add Testcontainers to your own test dependencies and the testkit will start a PostgreSQL container when
**no database was named**:

```xml
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>postgresql</artifactId>
    <version>1.21.4</version>
    <scope>test</scope>
</dependency>
```

**The version is spelled out here on purpose**, unlike the `org.kekrop.framework` coordinates above. Those
omit it because the reactor's own version note covers them; for a third-party artifact there is no such
source — the testkit declares Testcontainers at `provided` scope, which reaches no consumer, and its
`dependencyManagement` does not reach you either, so a copy-pasted snippet without a version fails with
`'dependencies.dependency.version' ... is missing`. `1.21.4` is the version the testkit itself compiles
and tests against; any 1.x that still carries `PostgreSQLContainer` works, and if your project already
imports `org.testcontainers:testcontainers-bom` in its own `dependencyManagement`, drop the `<version>`
line and let the BOM decide.

The rule is fixed, and the order is the point:

1. **you named a database** (an environment variable is set, or a default is configured) → it is used;
2. **you named none, and Testcontainers is on the classpath** → the testkit starts a container;
3. **neither** → the test fails, naming both remedies.

A database you named always wins, because naming one is a deliberate act — it is how CI and a shared
stand work, and an automatic container must not quietly take over from it.

**The image is `postgres:18.4-alpine`**, pinned exactly. Override it if your project runs a different
version, or an image that merely speaks PostgreSQL — **naming a tag or a digest**: a bare `"postgres"` is
refused at `build()`, because docker would resolve it as the floating `:latest`, which is the one thing
the exact default exists to avoid. Which image is right stays your call; that a choice was made does not.

```java
    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
            .jdbcUrlVariable("MYAPP_IT_JDBC_URL")      // still wins whenever it is set
            .containerImage("postgres:17-alpine")      // used only when it is not
            .build();
```

**Forcing one mode.** Testcontainers sometimes arrives transitively, through a test dependency of a test
dependency, into a project whose tests are meant to reach a shared database — or the reverse. That is the
one case the automatic rule cannot decide for you, so there is an override:

```java
            .mode(TestDatabaseMode.ENVIRONMENT)      // never start a container, whatever is on the classpath
            .mode(TestDatabaseMode.TESTCONTAINERS)   // always start one, whatever the environment names
```

A fixture pinned to `TESTCONTAINERS` needs no `jdbcUrlVariable(...)` at all — nothing would read it. Every
other mode still requires one. And when a pinned mode cannot serve, the failure says it was pinned, so you
are never left wondering why the other mode was not tried.

**Two things worth knowing before they surprise you:** there is **one container per image per test JVM**,
started by the first class that needs it, shared by every later class and stopped when the JVM exits
(a killed JVM leaves it to Testcontainers' reaper); the per-test schema reset still runs inside it, which is
why test classes must not run in parallel against it; and you still need
your own JDBC driver — it arrives with your dialect module, exactly as in the named-database mode.

**Connection hardening in container mode.** On a loaded host (Docker Desktop's port proxy in particular)
the first connections to a fresh container can stall or be reset. In this mode only, the testkit therefore:

* hands out the container's JDBC URL with `sslmode=disable`, `gssEncMode=disable`, `connectTimeout=60` and
  `socketTimeout=300` (seconds) added: no SSL or GSS negotiation against the local container, and explicit
  timeouts, so a transient stall waits while a real hang still fails. The named-database URL you supply is
  never touched;
* after the container starts and before its settings are handed out, runs a bounded **connect probe**: real
  JDBC connections with a short backoff and a 60 s deadline, retrying only transport failures of connection
  establishment (SQLState class `08`, or an `IOException` cause). Any other failure (a missing driver,
  authentication, an unknown database) fails at once with a `KekropTestkitException`, with no
  recreation. When the deadline passes with transport failures only, the testkit stops that container,
  starts one fresh container and probes it the same way (once, never a loop), so the worst-case start
  doubles; if the second container also reaches the deadline, the exception names its last connect
  failure as cause and carries the first container's as suppressed. The probe opens real connections, so a **JDBC driver must be on
  your test classpath from the first acquisition**, not only when the first test opens its database;
* establishes every later connection of the fixture (the per-class schema-reset connection and the
  `DataSource` each test's `KekropDatabase` opens through) with the same transport-only retry and a 20 s
  per-connect deadline; anything that is not a transport failure is rethrown unchanged as the original
  `SQLException`. A connect in flight is bounded by `connectTimeout`, so one connect can take about 80 s.

No setting turns this off or tunes it, and the pool and the environment mode are unchanged.

## 4. Where the database is resolvable, and where it is not

A `KekropDatabase` parameter is resolvable on a **`@Test`, `@BeforeEach` or `@AfterEach`** parameter.

A **test-class constructor** parameter and a **`@BeforeAll`** parameter are deliberately **not**
supported: the database is opened per test, which is strictly after the test instance has been
constructed — and, under `@TestInstance(PER_CLASS)`, after `beforeAll` too. Asking for one there fails
with a message naming both cases and this reason, rather than a bare "not resolvable".

If a test needs raw JDBC beside the framework path, `DATABASE.settings()` returns the resolved
`ConnectionSettings`; its `openConnection()` opens an unpooled `java.sql.Connection` against
them directly, so a caller does not have to re-derive the `DriverManager` overload choice by hand — the
caller owns the returned connection and closes it, typically in try-with-resources.

## 5. When no database can be found

The testkit **fails the test**. There is no auto-skip, no `@EnabledIf` detection and no in-memory
substitute anywhere in it — a green run that silently tested nothing is a false negative, which is worse
than a red build. The failure lists every mode and what to do to make it available, so it tells you the
remedy rather than only the symptom.

## 6. What the testkit does not do

* **It does not provision a database for you unless you asked it to.** In the named-database mode,
  bringing one up — a `docker compose` recipe, a per-run script, a CI service container, a shared stand —
  stays yours. The Testcontainers mode (Testcontainers mode, above) is the one case where the testkit provisions, and only when
  you put Testcontainers on your own test classpath and named no database.
* **It does not decide your framework configuration beyond the two parameters above.** The dialect is
  auto-selected from the one on your test classpath; pool size and the schema orphan policy stay at the
  framework's own documented defaults.
* **It is not a runtime dependency.** Nothing here belongs on an application's classpath — `test` scope
  only.

---

For the framework's own use of this scaffolding, see [`kekrop-database-it`](../kekrop-database-it/README.md). The
database feature itself is described in [`kekrop-database`](../kekrop-database/README.md).
