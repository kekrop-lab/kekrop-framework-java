# Kekrop

**A Java framework where you write annotations such as `@Table` or `@Get`, and the build generates the matching code and weaves it into your classes. No runtime agent, and no classpath scanning for your routes and tables.**

## A REST route that reads a row from the database

```java
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

@Table                                            // a PostgreSQL table, created at startup
public class Book implements KekropEntity {
    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    public String title;
}
```

```java
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.web.Get;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Route;

@Route("/books")                                  // GET /books/42  ->  {"id":42,"title":"Dune"}
public final class BookRoutes {
    @Get("/{id}")
    public static BookView one(BookPath path) throws KekropNotFoundException {
        Book book = KekropDatabase.get().table(Book.class).get(path.id())
                .orElseThrow(() -> new KekropNotFoundException("No such book"));
        return new BookView(book.id(), book.title);
    }
}
```

```java
import org.kekrop.web.PathGroup;

@PathGroup
public interface BookPath {

    long id();
}
```

```java
public record BookView(long id, String title) {
}
```

Each type is a file of its own, in `src/main/java/com/example/`, and the file starts with `package com.example;` (the
examples here leave that line out; the `mainClass` of the pom below is `com.example.Main`). Without the package line
`package-app` fails the build and names the class it found instead. `save()`, `delete()`, the SQL, the routing and the
JSON are generated at build time. The build also writes an OpenAPI document of your routes, which the server can serve. Adding a book, listing all of them
and answering `409` for a duplicate are in the [`kekrop-web` README](kekrop-web/README.md#with-a-database-a-duplicate-is-a-409).

## Requirements

* **Java 25** and **Maven 3.9**.
* **PostgreSQL 18** for everything that stores data: the database feature, mail and web idempotency. Kekrop refuses to
  start on another major version.

## How to connect

A complete `pom.xml` for the example above (the Java level is not optional: Kekrop needs Java 25, and Maven compiles
for Java 8 unless told otherwise):

The `kekrop.version` shown is the newest one on Maven Central; the releases between are on
[GitHub](https://github.com/kekrop-lab/kekrop-framework-java) and are built from source.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>

  <groupId>com.example</groupId>
  <artifactId>bookshop</artifactId>
  <version>1.0.0</version>

  <properties>
    <maven.compiler.release>25</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <kekrop.version>0.46.0</kekrop.version>
  </properties>

  <dependencies>
    <!-- One dependency per feature; see the table below. -->
    <dependency>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-web-core</artifactId>
      <version>${kekrop.version}</version>
    </dependency>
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
              <goal>generate</goal>              <!-- runs right after compile -->
            </goals>
          </execution>
          <execution>
            <id>app</id>
            <goals>
              <goal>package-app</goal>           <!-- optional: a runnable target/app/ -->
            </goals>
            <configuration>
              <mainClass>com.example.Main</mainClass>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
```

The plugin goes in once per Maven module that holds annotated classes: in a project of several modules, put it in the
parent `pom.xml` under `<build><plugins>`, so that every module inherits it. A module where it did not run is built
without the generated code. The build of a module that depends on it then fails with `Kekrop found annotated classes
that were never processed`, naming the dependency, a class and its annotation: run the plugin's `generate` in that
module, or rebuild that artifact with it. [Not every case is caught](kekrop-maven-plugin/README.md#a-module-where-the-plugin-did-not-run).
Nothing goes under the plugin: each feature's build-time part is found by itself.

Before the first start, the database and its user must exist: Kekrop creates tables, not databases. For a quick local
one:

```
docker run -d --name bookshop-db -p 5432:5432 -e POSTGRES_DB=bookshop -e POSTGRES_USER=bookshop -e POSTGRES_PASSWORD=change-me postgres:18
```

Then create `src/main/resources/kekrop.properties`, naming that database:

```properties
database.url=jdbc:postgresql://localhost:5432/bookshop
database.user=bookshop
database.password=change-me
```

An environment variable always wins over the file (`DATABASE_PASSWORD`), so real passwords need not be in it. Then
`mvn package` and run:

```java
import org.kekrop.lifecycle.KekropLifecycle;

public final class Main {

    public static void main(String[] args) {
        KekropLifecycle.start();     // starts every Kekrop module on the classpath: the database, the web server, ...
        Book book = new Book();      // something to read: one book on every start
        book.title = "Dune";
        book.save();                 // INSERT; the database assigns the id
    }
}
```

```
$ cd target/app && java -jar *.jar
$ curl localhost:8080/books/1
{"id":1,"title":"Dune"}
```

Send the `curl` only after the log line `kekrop-web listening on port 8080.` appears: the server opens its port at the end
of the start, which can take several seconds, and an earlier request gets no connection. (The line is the same through
`java.util.logging` and through SLF4J.)

**Things that surprise people**

* **One version everywhere.** Every Kekrop module and the plugin must have the same version, so use one property. A
  mismatch fails the build with `Kekrop version mismatch`.
* **The server listens on port 8080**, on all interfaces. Set `web.port` (or `WEB_PORT`) to change it.
* **The database is checked at startup.** Tables are created, and kept in step with your classes. A change that
  could lose data (dropping or renaming a column, changing a type) is refused until you write a change-log entry.
* **Two programs on one database need two table prefixes.** Every table with your prefix (default `kekrop_`) that your
  program has no class for counts as an orphan: the second program refuses to start, and its suggested change-log entry
  would drop the first program's table. Give each program its own `database.table-name-prefix`, for example
  `signup_` in the second one.
* **Kekrop installs no shutdown hook.** Ctrl-C and `kill` end the JVM without stopping the modules. To stop them
  cleanly, keep the handle (`KekropLifecycleHandle handle = KekropLifecycle.start();`) and add
  `Runtime.getRuntime().addShutdownHook(new Thread(handle::shutdown));` after it; the
  [`kekrop-lifecycle` README](kekrop-lifecycle/README.md#the-shortest-working-example) shows a complete `main`. A
  program with no web server also needs something to keep it alive, such as `Thread.currentThread().join()` at the end
  of `main`: the scheduler and the mail sender run on background threads that do not hold the process open.
* **Log lines go to the console through `java.util.logging` unless you add an SLF4J provider.** SLF4J (Jetty brings
  its API) prints its own one-time warning about the missing provider; Kekrop's lines still appear, two lines each. For
  one clean line each, add `slf4j-simple` to the `<dependencies>` and, optionally, a `src/main/resources/simplelogger.properties`:

  ```xml
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-simple</artifactId>
    <version>2.0.17</version>
  </dependency>
  ```

  ```properties
  org.slf4j.simpleLogger.showDateTime=true
  org.slf4j.simpleLogger.dateTimeFormat=HH:mm:ss
  org.slf4j.simpleLogger.showThreadName=false
  org.slf4j.simpleLogger.showShortLogName=true
  ```
* **Build with Maven.** The generated code is added after compilation, so run `mvn package`, not only your IDE's
  compile.

## I need ... add this ... read this

Add the plugin once (above), then one dependency per feature, always with `${kekrop.version}`:

| I need | Add this (`org.kekrop.framework`) | Read this |
|---|---|---|
| REST routes, WebSocket, OpenAPI | `kekrop-web-core` | [kekrop-web](kekrop-web/README.md) |
| Safe retries of `POST` with `Idempotency-Key` | `kekrop-web-idempotency` (and the database) | [kekrop-web-idempotency](kekrop-web-idempotency/README.md) |
| PostgreSQL tables from classes | `kekrop-database-postgres` | [kekrop-database](kekrop-database/README.md) |
| Outgoing mail through your transaction | `kekrop-mail` (and the database) | [kekrop-mail](kekrop-mail/README.md) |
| A static method that runs on a schedule | `kekrop-scheduler` | [kekrop-scheduler](kekrop-scheduler/README.md) |
| Fixed lists on plain enums | `kekrop-reference` | [kekrop-reference](kekrop-reference/README.md) |
| External names for enum constants | `kekrop-enum-code` (`kekrop-web-core` brings it) | [kekrop-enum-code](kekrop-enum-code/README.md) |
| A log line around a method call | `kekrop-logger` | [kekrop-logger](kekrop-logger/README.md) |
| Health, readiness and metrics endpoints | `kekrop-monitor` | [kekrop-monitor](kekrop-monitor/README.md) |
| Your own counters and timers | `kekrop-metrics` | [kekrop-metrics](kekrop-metrics/README.md) |
| Pages of results | `kekrop-paging` (the database and reference features bring it) | [kekrop-paging](kekrop-paging/README.md) |
| Modules that start and stop in order, one settings file | `kekrop-lifecycle` (every runtime module brings it) | [kekrop-lifecycle](kekrop-lifecycle/README.md) |
| Tests against a clean PostgreSQL | `kekrop-database-testkit` (`test` scope) | [kekrop-database-testkit](kekrop-database-testkit/README.md) |
| Tests of the mail you send | `kekrop-mail-testkit` (`test` scope) | [kekrop-mail-testkit](kekrop-mail-testkit/README.md) |
| A runnable `target/app/`, a settings example | the plugin goals | [kekrop-maven-plugin](kekrop-maven-plugin/README.md) |
| My own annotation and handler | `kekrop-api`, `kekrop-engine` | [HANDLERS.md](HANDLERS.md) |

Each README shows the dependency, the shortest working example, every annotation, the settings and what the module
does not do. The Javadoc of the annotations is the contract of each member.

Javadoc online:
[web](https://javadoc.io/doc/org.kekrop.framework/kekrop-web) ·
[web idempotency](https://javadoc.io/doc/org.kekrop.framework/kekrop-web-idempotency) ·
[database](https://javadoc.io/doc/org.kekrop.framework/kekrop-database) ·
[PostgreSQL](https://javadoc.io/doc/org.kekrop.framework/kekrop-database-postgres) ·
[mail](https://javadoc.io/doc/org.kekrop.framework/kekrop-mail) ·
[scheduler](https://javadoc.io/doc/org.kekrop.framework/kekrop-scheduler) ·
[reference](https://javadoc.io/doc/org.kekrop.framework/kekrop-reference) ·
[enum codes](https://javadoc.io/doc/org.kekrop.framework/kekrop-enum-code) ·
[logger](https://javadoc.io/doc/org.kekrop.framework/kekrop-logger) ·
[monitor](https://javadoc.io/doc/org.kekrop.framework/kekrop-monitor) ·
[metrics](https://javadoc.io/doc/org.kekrop.framework/kekrop-metrics) ·
[paging](https://javadoc.io/doc/org.kekrop.framework/kekrop-paging) ·
[lifecycle](https://javadoc.io/doc/org.kekrop.framework/kekrop-lifecycle) ·
[database testkit](https://javadoc.io/doc/org.kekrop.framework/kekrop-database-testkit) ·
[mail testkit](https://javadoc.io/doc/org.kekrop.framework/kekrop-mail-testkit) ·
[annotation API](https://javadoc.io/doc/org.kekrop.framework/kekrop-api) ·
[engine](https://javadoc.io/doc/org.kekrop.framework/kekrop-engine)

## Your own annotation and handler

A feature is an annotation plus a build-time handler that says what to do with whatever the annotation marks. This one
adds `public int answer()` to every class marked `@WithAnswer`.

```java
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.kekrop.api.KekropTrigger;

@KekropTrigger                              // "a build-time handler reacts to me"
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)           // readable at build time, invisible at run time
public @interface WithAnswer {
}

```

```java
import java.lang.annotation.Annotation;

import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

public final class WithAnswerHandler implements Handler {

    @Override
    public Class<? extends Annotation> handles() {
        return WithAnswer.class;                    // the one annotation this handler owns
    }

    @Override
    public void handle(Context ctx) {
        // Builds:  public int answer() { return 42; }
        var intType = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
        var answer = new KekropPlainMethodBuilder("answer", new KekropReturnTypeBuilder(intType).build())
                .withOwnClass(ctx.currentClass())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new ReturnStatementBuilder()
                        .withExpression(new IntLiteralExpressionBuilder().withValue(42).build())
                        .build())
                .build();
        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(answer);   // changing the class marks it changed
    }
}
```

* The annotation and the handler are two modules: the annotation module ships into your app, the handler runs only
  in the build. Register the handler in `META-INF/services/org.kekrop.engine.Handler` (one line, its class name).
* To let the plugin find the handler from one dependency, put `META-INF/kekrop/handler.properties` into the
  annotation module: `handler = com.example:answer-handler:1.0.0`.
* The class is changed after compilation, so your own code cannot call `answer()` directly. Declare it as a `default`
  method of an interface your class implements, as `KekropEntity.save()` is, and the handler's method overrides it.

The whole tutorial, with the `Context` methods, how handlers are ordered and a complete handler that wraps a method
and calls your static method in `finally` (`@Timed`), is in [HANDLERS.md](HANDLERS.md).

## Limitations

* **There is no decompiler.** An existing method body is carried over as one block and its inside cannot be edited. A
  handler changes behaviour by wrapping: it moves the original body into a helper (private in `@Loggable`) and generates a new method
  that calls it (this is how `@Loggable` works). Only code a handler generates is built as a model.
* **A rebuilt class keeps its source file name**, so stack traces still show `File.java:line`, and the line numbers
  inside method bodies that were carried over unchanged. Some other class attributes are not carried over.
* **A rewritten method or field loses annotations held only as type annotations**, such as `List<@NotBlank String>` or
  a JSpecify `@Nullable`.
* **Unsupported shapes fail the build with a clear message**; they are never compiled into wrong code.
  More in [HANDLERS.md](HANDLERS.md#limits-read-before-you-write-a-handler).

## Beta

Kekrop is a **public beta** (`0.x`). The features work end to end, but the public API may still change in a way that
is not backward compatible before `1.0`: the annotations, the `Handler` and `Context` types, the settings and the
plugin wiring. If you hit a limitation or anything that surprises you, please open an issue.

## License

Apache License 2.0, see [LICENSE](LICENSE).

---

## For contributors

* **Build from source:** you need Java 25, Maven 3.9 and access to Maven Central. `mvn clean install -DskipTests`
  builds the modules and installs them into `~/.m2` under the `<revision>` of the root `pom.xml`. `mvn clean install`
  also runs the tests; the database tests then need either a running Docker daemon (they pull
  `postgres:18.4-alpine`) or your own PostgreSQL 18 given through `KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and
  `KEKROP_IT_DB_PASSWORD`.
* **The core** is `model <- bytecode <- engine <- maven-plugin`: [model](kekrop-model/README.md),
  [bytecode](kekrop-bytecode/README.md) (the JDK Class-File API), [engine](kekrop-engine/README.md) (runs the
  handlers in order) and the Maven plugin around it.
* **A feature is a pair or more:** the runtime module(s) that ship into the application and a `-handler` module
  that runs in the build only. Handlers: [logger](kekrop-logger-handler/README.md),
  [database](kekrop-database-handler/README.md), [web](kekrop-web-handler/README.md),
  [reference](kekrop-reference-handler/README.md), [scheduler](kekrop-scheduler-handler/README.md).
  Runtimes behind a feature: [kekrop-web-core](kekrop-web-core/README.md),
  [kekrop-database-core](kekrop-database-core/README.md), [kekrop-database-postgres](kekrop-database-postgres/README.md).
* **Test rigs, not published:** [kekrop-database-it](kekrop-database-it/README.md),
  [kekrop-database-e2e](kekrop-database-e2e/README.md), [kekrop-web-e2e](kekrop-web-e2e/README.md),
  [kekrop-mail-e2e](kekrop-mail-e2e/README.md), [kekrop-scheduler-e2e](kekrop-scheduler-e2e/README.md), and the
  fixtures [kekrop-sample](kekrop-sample/README.md), [kekrop-sample-handler](kekrop-sample-handler/README.md),
  [kekrop-broken-sample](kekrop-broken-sample/README.md). The `-e2e` modules are built only with their Maven profile
  (`database-e2e`, `web-e2e`, `mail-e2e`, `scheduler-e2e`).
* **The design of record** is the set of facts under [`docs/`](docs/): one folder per module, plus
  [`docs/framework/`](docs/framework/) for the cross-cutting design.
