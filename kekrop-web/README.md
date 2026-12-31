# `kekrop-web`: REST and WebSocket with annotations

Write a static method, put `@Get` or `@Post` on it, and it is a REST route. The path, the query, the headers, the
cookies and the JSON body are bound for you. The build checks the whole route table and writes the dispatching
code, so there is no reflection and no classpath scanning for routing at run time. The build also produces
OpenAPI and AsyncAPI documents of your routes.

The feature is made of three modules. You add one of them:

| Module | What it is |
|---|---|
| `kekrop-web-core` | **Add this one.** The server (Jetty 12), JSON (Jackson), error bodies, CORS, uploads, documents. It brings `kekrop-web` with it. |
| `kekrop-web` | This module. The annotations and the small types you use in your code (`Response`, the ready-made exceptions, ...). |
| `kekrop-web-handler` | Build-time code generator. Internal: found by the Maven plugin by itself, never added by you. |

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-web-core</artifactId>
    <version>${kekrop.version}</version>
  </dependency>
  <!-- Only needed when you write @Nullable (org.jetbrains.annotations) in your code. -->
  <dependency>
    <groupId>org.jetbrains</groupId>
    <artifactId>annotations</artifactId>
    <version>26.0.2</version>
    <scope>provided</scope>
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

All Kekrop modules and the plugin must have the same version, or the build fails with `Kekrop version mismatch`.
The generated code is added right after compilation, so build with Maven (`mvn package`), not with your IDE's
own compile alone.

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

Three small files. A route class, a path group and a result:

```java
package com.example;

import org.kekrop.web.Get;
import org.kekrop.web.Route;

@Route("/hello")
public final class HelloRoutes {

    private HelloRoutes() {
    }

    @Get("/{name}")
    public static Greeting hello(NamePath path) {
        return new Greeting("Hello, " + path.name() + "!");
    }
}
```

```java
package com.example;

import org.kekrop.web.PathGroup;

@PathGroup
public interface NamePath {
    String name();
}
```

```java
package com.example;

public record Greeting(String text) {
}
```

Start the application from a `main` method (this starts every Kekrop module on the classpath, here the web
server):

```java
package com.example;

import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;

public final class Main {

    public static void main(String[] args) {
        KekropLifecycleHandle handle = KekropLifecycle.start();
        Runtime.getRuntime().addShutdownHook(new Thread(handle::shutdown));   // stops the modules on Ctrl-C and kill
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar` (the `package-app` execution in the plugin
snippet above makes `target/app/`).

```
$ curl localhost:8080/hello/Ann
{"text":"Hello, Ann!"}
```

**Stopping.** The server keeps the process alive, so `main` may end after `start()`. Kekrop installs **no** shutdown
hook: without the second line of `main`, Ctrl-C and `kill` end the JVM at once and the modules are not stopped. With
it, the hook runs `handle.shutdown()`, which stops the modules in the reverse order of the start. The
`Stopping module ...` lines of that appear in the log when it goes through SLF4J (see below); with
`java.util.logging` they may be missing although the shutdown ran.

The server listens on port **8080** on all interfaces. Change it with `web.port` in a `kekrop.properties` file
on the classpath (for example `src/main/resources/kekrop.properties`) or with the environment variable
`WEB_PORT`. No other setting is needed to start.

Two things that surprise people:

* **Route methods are `static`.** The route class is never created; it is only a routing table.
* **The log lines may look plain.** Kekrop logs through SLF4J only when it has a provider (Jetty brings just the
  API). Without one, SLF4J prints its own one-time warning about the missing provider and Kekrop writes the
  startup output and the settings in force to the console through `java.util.logging`, on two lines each. For
  one clean line each, add a provider to the `<dependencies>`, nothing else is needed:

  ```xml
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-simple</artifactId>
    <version>2.0.17</version>
  </dependency>
  ```

## Add, list and read: a small service

A complete set of routes over a list kept in memory (it is lost on restart; a database version follows). Each type is a
file of its own.

```java
package com.example;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.KekropBadRequestException;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Post;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

@Route("/books")
public final class BookRoutes {

    private static final List<Book> BOOKS = new CopyOnWriteArrayList<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private BookRoutes() {
    }

    @Post
    @Status(201)
    public static Book add(@Body NewBook body) throws KekropBadRequestException {
        if (body.title().isBlank()) {
            throw new KekropBadRequestException("The title must not be blank.");
        }
        Book book = new Book(NEXT_ID.getAndIncrement(), body.title());
        BOOKS.add(book);
        return book;
    }

    @Get
    public static List<Book> list() {
        return BOOKS;
    }

    @Get("/{id}")
    public static Book one(BookPath path) throws KekropNotFoundException {
        return BOOKS.stream()
                .filter(book -> book.id() == path.id())
                .findFirst()
                .orElseThrow(() -> new KekropNotFoundException("No such book"));
    }
}
```

```java
package com.example;

public record NewBook(String title) {
}
```

```java
package com.example;

public record Book(long id, String title) {
}
```

```java
package com.example;

import org.kekrop.web.PathGroup;

@PathGroup
public interface BookPath {

    long id();
}
```

```
$ curl -i -X POST localhost:8080/books -H 'Content-Type: application/json' -d '{"title":"Dune"}'
HTTP/1.1 201 Created
{"id":1,"title":"Dune"}

$ curl localhost:8080/books
[{"id":1,"title":"Dune"}]

$ curl localhost:8080/books/1
{"id":1,"title":"Dune"}

$ curl localhost:8080/books/9
{"status":404,"title":"Not Found","detail":"No such book","code":"NOT_FOUND"}
```

**A `POST` needs the `Content-Type: application/json` header.** `curl -d` alone sends a form and the answer is
`415 Unsupported Media Type`.

## With a database: a duplicate is a 409

The same routes over a database table, see [`kekrop-database`](../kekrop-database/README.md). Add
`kekrop-database-postgres` to the build and the `database.*` settings to `kekrop.properties`. The `Book` record becomes
this entity, with a unique index on `isbn`:

```java
package com.example;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

@Table(indexes = {@Index(columns = {"isbn"}, unique = true)})
public class Book implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    private String title;

    @Attribute(type = ColumnType.STRING, length = 20, notNull = true)
    private String isbn;

    public Book() {
    }

    public Book(String title, String isbn) {
        this.title = title;
        this.isbn = isbn;
    }

    public String title() {
        return title;
    }
}
```

and the routes read and write it. `NewBook` gets an `isbn`, and `BookView` is the answer the client sees:

```java
package com.example;

import java.sql.SQLException;
import java.util.List;

import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.KekropConflictException;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Post;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

@Route("/books")
public final class BookRoutes {

    private BookRoutes() {
    }

    @Post
    @Status(201)
    public static BookView add(@Body NewBook body) throws KekropConflictException {
        Book book = new Book(body.title(), body.isbn());
        try {
            book.save();
        } catch (KekropDatabaseException e) {
            if (e.getCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new KekropConflictException("A book with this ISBN exists already.", e);
            }
            throw e;
        }
        return new BookView(book.id(), book.title());
    }

    @Get
    public static List<BookView> list() {
        return KekropDatabase.get().table(Book.class).fetch().stream()
                .map(book -> new BookView(book.id(), book.title()))
                .toList();
    }

    @Get("/{id}")
    public static BookView one(BookPath path) throws KekropNotFoundException {
        Book book = KekropDatabase.get().table(Book.class).get(path.id())
                .orElseThrow(() -> new KekropNotFoundException("No such book"));
        return new BookView(book.id(), book.title());
    }
}
```

```java
package com.example;

public record NewBook(String title, String isbn) {
}
```

```java
package com.example;

public record BookView(long id, String title) {
}
```

The second `POST` with the same `isbn` answers `409` with the code `CONFLICT`.

## A bit more: query, body and errors

```java
@QueryGroup
public interface GreetingQuery {
    @Query(def = "1")          // a default; without it the value is required
    int times();

    @Query
    @Nullable String suffix(); // @Nullable: may be absent
}

public record NewGreeting(String name, @Nullable String nickname) {
}

@Get("/{name}")
public static Greeting hello(NamePath path, GreetingQuery query) {
    String text = "Hello, " + path.name() + (query.suffix() == null ? "" : query.suffix()) + "!";
    return new Greeting(text.repeat(query.times()));
}

@Post
@Status(201)
public static Greeting create(@Body NewGreeting body) throws KekropBadRequestException {
    if (body.name().isBlank()) {
        throw new KekropBadRequestException("The name must not be blank.");
    }
    return new Greeting("Hello, " + (body.nickname() != null ? body.nickname() : body.name()) + "!");
}
```

* A value that is missing or is no number (`?times=x`) answers `422` with the code `INVALID_PARAMETER`.
* A JSON body that lacks `name` answers `422` with the code `INVALID_BODY`. A member is optional only when it is
  `@Nullable`.
* A present member of the wrong type, such as `"five"` for an `int`, is `422` with `INVALID_BODY` too. A member the
  record does not declare is ignored, unless the type is marked `@StrictBody`.
* The `@Nullable` to use is the one of `org.jetbrains.annotations`. A `TYPE_USE`-only one (JSpecify) is not seen, so
  the member stays required.
* **What a body record may hold:** `String`, `int`, `long`, `double`, `boolean`, `BigDecimal`, `LocalDate` and
  `Instant` (ISO-8601 text in the JSON), enums, `UUID`, `URI`, `Locale`, `Currency` and `java.util.Date` (a JSON
  string), a `List` of those, and other records. For example
  `record NewBook(String title, String author, int year, List<String> tags, Address publisher)` takes
  `{"title":"Dune","author":"Frank Herbert","year":1965,"tags":["sf"],"publisher":{"city":"Philadelphia"}}`. A value
  that cannot be read, such as `"abc"` for a `UUID`, answers `400` with `MALFORMED_REQUEST`; so does an empty or
  blank string for a `UUID`, a `Currency` or a `Date`.
* **Other `java.time` types stop the build.** `LocalDateTime`, `LocalTime`, `OffsetDateTime`, `OffsetTime`,
  `ZonedDateTime`, `Year`, `YearMonth`, `MonthDay`, `Duration`, `Period`, `ZoneId` and `ZoneOffset` can be neither
  read nor written as JSON, so a request or response body that holds one fails the build. Use `Instant`,
  `LocalDate` or `String`. The error names the route and the member, for example (the rule number at its end is
  left out):
  `route com.example.BookRoutes#create(): the request body holds java.time.LocalDateTime at 'published', which the JSON mapper can never read; use java.time.Instant, java.time.LocalDate or String instead`
* A thrown `KekropBadRequestException` answers `400`. The other ready-made exceptions are
  `KekropUnauthorizedException` (401), `KekropForbiddenException` (403), `KekropNotFoundException` (404),
  `KekropConflictException` (409) and `KekropTooManyRequestsException` (429). Every error is an RFC 7807
  `application/problem+json` body with `status`, `title`, `detail` and a machine-readable `code`.
* Query, header, cookie and path values never come in as bare parameters. They come as an interface (a
  *group*) that you declare and the build implements.

## Annotations

All annotations are in the package `org.kekrop.web`, except `@Code`. Where they go: **class** means the route
class, **method** a route method, **parameter** a parameter of a route method, **group member** a method of a
group interface.

### Routes

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Route` | Path prefix of every route in the class. Optional. | class | `@Route("/items")` |
| `@Get` `@Post` `@Put` `@Patch` `@Delete` `@Options` `@Head` | Makes the method a route for that verb, with an optional path (`{name}` is a whole segment). Repeatable: one method may serve several paths or verbs. `HEAD` and `OPTIONS` are served for you when you do not write them. | method | `@Get("/{id}")` |
| `@Status` | Status code of the success answer. Default `200`; always `204` for a `void` method and for an [`Outcome<Void, R>`](REFERENCE.md#responses-status-codes-and-errors) route. | method | `@Status(201)` |
| `@Body` | Binds the request body (JSON, or `multipart/form-data` when the type holds an `UploadedFile`). | parameter | `@Body ItemRequest body` |
| `@MaxBodySize` | Size limit in bytes of the request body for this one route, instead of `web.max-body-size-bytes`. Not for multipart routes. | method | `@MaxBodySize(65536)` |
| `@ConditionalGet` | Lets a `@Get` or `@Head` route that returns `Response<T>`, or `Outcome<T, R>` with a body type (not `Outcome<Void, R>`), answer `304 Not Modified` with `Response.notModified(tag)`. | method | `@ConditionalGet` |
| `@Idempotent` | Runs the route once per `Idempotency-Key`; a repeat gets the stored answer. Needs [`kekrop-web-idempotency`](../kekrop-web-idempotency/README.md) and PostgreSQL 18. | method | `@Idempotent(keep = "PT1H")` |

### Request values (groups)

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@PathGroup` | Interface whose methods are the `{...}` values of the path. | interface | `@PathGroup interface IdPath { long id(); }` |
| `@QueryGroup` | Interface whose methods are query parameters. | interface | `@QueryGroup interface ItemQuery {...}` |
| `@HeaderGroup` | Interface whose methods are request headers. | interface | `@HeaderGroup interface Auth {...}` |
| `@CookieGroup` | Interface whose methods are request cookies. | interface | `@CookieGroup interface Session {...}` |
| `@Query` | Names a query parameter (default: the method name). `def` is a default value used when the parameter is absent. | group member | `@Query(def = "10") int limit();` |
| `@Header` | Names a request header (default: the method name in `Kebab-Case`). | group member | `@Header("X-Echo") String echo();` |
| `@Cookie` | Names a request cookie (default: the method name). | group member | `@Cookie("session") String session();` |
| `@ClientIp` | Binds the client address as a `String`. It is the address of the connection, or the address from `Forwarded` / `X-Forwarded-For` when `web.trusted-proxies` names the proxy in front of you. | parameter | `@ClientIp String ip` |

A group member is required unless it is `@Nullable` or has a `def`. A `List` member is never required: when
its key or header is absent it is an empty list, and a `def` on it is ignored. Allowed types: `String`, `int`, `long`,
`boolean`, `BigDecimal`, `LocalDate`, `Instant`, an enum, and `List` of those. `PageQuery` is a ready-made
`@QueryGroup` with `page()` (from 0, default 0) and `size()` (default 25, at most `web.page-size-max`).

### Errors and result shapes

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@StatusCode` | HTTP status of an exception (and of a refusal record). Inherited by subclasses. | exception class | `@StatusCode(409)` |
| `@ErrorCode` | Machine-readable `UPPER_SNAKE` code of an exception or a refusal, written as `code` in the error body. | exception class | `@ErrorCode("STOCK_LOW")` |
| `@Variants` | Marks a `sealed` interface as a tagged union; `by` names the JSON property that tells the variants apart. | sealed interface | `@Variants(by = "kind")` |
| `@Variant` | The tag of one record of that union. | record | `@Variant("card")` |
| `@StrictBody` | Refuses members of the JSON body that the type does not declare (`422`, `UNKNOWN_MEMBER`). By default they are ignored. | body type | `@StrictBody record Item(...)` |
| `@Code` | From [`kekrop-enum-code`](../kekrop-enum-code/README.md). The external name of an enum constant in JSON, parameters and documents. | enum constant | `@Code("sleightOfHand")` |

### Interceptors

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Intercepts` | Put on your own marker annotation. Names the `Interceptor<T>` that runs for every route carrying the marker; `after` orders interceptors. | annotation | `@Intercepts(SecuredInterceptor.class)` |

An interceptor can refuse a request (log in, rate limit) and hand a value to the route, such as the logged-in
user: see [Interceptors](REFERENCE.md#interceptors).

### WebSockets

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Socket` | Makes the class a WebSocket endpoint at that path. | class | `@Socket("/game/{id}")` |
| `@OnOpen` | Static method that runs when a client connects. | method | `@OnOpen` |
| `@OnMessage` | Static method for messages whose `type` field equals the label. | method | `@OnMessage("chat")` |
| `@OnClose` | Static method that runs when a client leaves. | method | `@OnClose` |
| `@ToSender` | The return value goes to the connection that caused the event. | method | `@ToSender` |
| `@ToAddress` | The return value goes to every connection open on the same `@Socket` path. | method | `@ToAddress` |

An `@OnOpen`, `@OnMessage` or `@OnClose` method may also take its own connection, a
`KekropSocketConnection` parameter, with no annotation and at any position. Keep it to send to the client or to close
it later, from any thread:

```java
@Socket("/feed")
public final class FeedSocket {

    private static final Set<KekropSocketConnection> OPEN = ConcurrentHashMap.newKeySet();

    @OnOpen
    public static void opened(KekropSocketConnection connection) {
        OPEN.add(connection);
    }

    @OnClose
    public static void closed(KekropSocketConnection connection) {
        OPEN.remove(connection);                                  // or the set grows for ever
    }

    public static void disconnectAll() {                          // call it from a route, a timer, ...
        OPEN.forEach(connection -> connection.close(4001, "Please reconnect"));
    }
}
```

**Remove the connection in `@OnClose`.** Kekrop does not know your collection: without the removal it grows for ever.
The close code is `1000` or your own from `3000` to `4999`. Closing one user's connections from an HTTP route:
[WebSockets](REFERENCE.md#websockets).

**Keep-alive.** Off by default. `pingIntervalSeconds` above `0` makes the server ping every connection of the socket
and close one that stops answering:

```java
@Socket(value = "/live", pingIntervalSeconds = 20)
public final class LiveSocket {

    @OnClose
    public static void closed(KekropSocketConnection connection) {
        // also runs when the server gave up on a silent client
    }
}
```

A browser answers a ping by itself, with no code in the page. You need this behind a reverse proxy: the server's
writes to the proxy succeed although the client is gone, so without a ping it may never notice. Waiting time, close
code and the idle timeout: [Keep-alive](REFERENCE.md#keep-alive).

### Documentation

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Doc` | Text for the generated documents: description of a route class, summary of a route, a parameter or a field. | class, method, parameter, field | `@Doc("Finds an item.")` |
| `@Example` | One example value of a field in the documents. Checked against the field's type at build time. | field, record component | `@Example("42")` |
| `@ResponseHeader` | Documents a response header you set by hand. Repeatable. | route method, exception class | `@ResponseHeader(name = "X-Total")` |
| `@ResponseHeaders` | The container of several `@ResponseHeader`. Java adds it for you; you rarely write it. | route method, exception class | |
| `@DownloadType` | The content types a route that returns a `DownloadFile` can answer, for the OpenAPI document. | method | `@DownloadType({"image/png", "image/jpeg"})` |

The repeatable annotations (`@Get` and the other verbs, `@ResponseHeader`) have container annotations
(`@Get.List`, ..., `@ResponseHeaders`) that the Java compiler uses when you repeat them. You never write the
`List` ones yourself.

## Settings

All settings are optional. Put them in `kekrop.properties` on the classpath or in environment variables
(`web.port` is `WEB_PORT`); an environment variable wins over the file. The main ones:

| Key | Default | Meaning |
|---|---|---|
| `web.port` | `8080` | Port of the server. `0` lets the system pick a free one. |
| `web.cors-allowed-origins` | empty | Origins allowed to call the API from a browser; `*` for any. By default no cross-origin call is allowed. |
| `web.api-document-http-enabled` | `false` | `true` serves the generated documents at `/kekrop/openapi.json` and `/kekrop/asyncapi.json`. |
| `web.max-body-size-bytes` | `1048576` | Largest JSON request body (1 MiB). |
| `web.max-upload-size-per-file-bytes` | 10 MiB | Largest uploaded file. |
| `web.page-size-max` | `100` | Largest `size` of `PageQuery`. |
| `web.trusted-proxies` | empty | Addresses of reverse proxies whose `X-Forwarded-For` is believed. |

The full list (threads, timeouts, access log, cookie and CORS options) is in
[Settings](REFERENCE.md#settings) of the reference. `mvn kekrop:config-example` writes
`target/kekrop.properties.example` with every key of every Kekrop module on your classpath.

## What it does not do

* No `application/x-www-form-urlencoded` bodies: JSON and multipart only.
* No wildcard or regex paths: a `{name}` is one whole path segment.
* No custom HTTP verbs; the seven above are all.
* No "after" interceptor: code that runs after the route is your own code.
* No access to the raw request: no request object, no map of all headers. What is missing is a build error, not a
  workaround.
* `LocalDateTime` and `UUID` are not path, query, header or cookie values. A body may hold a `UUID`.
* A route method must be `static`; the route class is never instantiated.

## More

* [Reference](REFERENCE.md): routing, parameter binding, validation and error codes, cookies, CORS, uploads and
  downloads, interceptors, WebSockets, generated documents, starting the server, all settings, metrics.
* [`kekrop-web-idempotency`](../kekrop-web-idempotency/README.md): safe retries.
* [`kekrop-monitor`](../kekrop-monitor/README.md): health and metrics endpoints.
* The [Javadoc](https://javadoc.io/doc/org.kekrop.framework/kekrop-web) of the annotations in `org.kekrop.web` is the contract of each member.
