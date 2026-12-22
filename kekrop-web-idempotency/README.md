# `kekrop-web-idempotency`: safe retries for `POST`, `PUT` and `PATCH`

A client that retries a request after a timeout must not create the order twice. With this module, a route
marked `@Idempotent` runs once per `Idempotency-Key` header. A repeat of the same request gets the stored
answer back and the route does not run again.

This module is the store behind `@Idempotent` (the annotation lives in [`kekrop-web`](../kekrop-web/README.md)).
It needs **PostgreSQL 18**: the keys and the stored answers live in one table of your application's database.

## Add it to your build

Next to the web and database dependencies of your application (see [`kekrop-web`](../kekrop-web/README.md)
and [`kekrop-database`](../kekrop-database/README.md)):

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-web-idempotency</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

Without it, the build of an application that uses `@Idempotent` fails and names this module. The version
must be the same as the version of every other Kekrop module and of `kekrop-maven-plugin`.

## The shortest working example

```java
@Route("/orders")
public final class OrderRoutes {

    private OrderRoutes() {
    }

    @Post
    @Status(201)
    @Idempotent
    public static Order place(@Body OrderRequest request) {
        return Orders.create(request);   // your code: runs once per key
    }
}
```

```
POST /orders
Idempotency-Key: 3f1c2a9e-5b7d-4c1e-9a52-0d6b8e4f7a10

{"item":"book","qty":1}
```

The first call runs `place` and answers `201`. The same request again, with the same key, answers `201` with the
same body and the header `Idempotent-Replayed: true`, and does not call `place`.

The key must be a random UUID of version 4, in the form `8-4-4-4-12` hexadecimal digits. The client makes it
up and sends the same one on every retry.

## What it does

* **Runs the route once.** The key is claimed, the route runs and its answer is stored, all in one database
  transaction. If the route throws, everything is rolled back and a retry runs the route again.
* **Replays the answer.** A repeat gets the stored status, body and headers. The route is not called.
* **Refuses a different request under the same key.** A repeat whose path or body differs answers `422`
  with the code `IDEMPOTENCY_KEY_REUSED`. The comparison uses a SHA-256 digest of the request target and body;
  the body itself is never stored.
* **Makes a concurrent repeat wait.** While the first call is still running, a repeat waits. After the first
  call ends the repeat gets its answer. If the first call takes longer than `wait-timeout-seconds`, the repeat
  answers `409` with the code `IDEMPOTENCY_KEY_IN_PROGRESS`.
* **Forgets old keys.** A stored answer is kept for the `keep` time of the route (24 hours by default). A
  scheduled job deletes expired rows, every hour by default.

## The annotation

`@Idempotent` is declared in `kekrop-web` and goes on a route method (see the
[annotation table of `kekrop-web`](../kekrop-web/README.md#annotations)). Every verb of the method must be
`@Post`, `@Put` or `@Patch`; anything else fails the build.

| Member | Default | Effect |
|---|---|---|
| `required` | `true` | `true`: a request without the header answers `400` `IDEMPOTENCY_KEY_REQUIRED`. `false`: such a request runs the route as if it were not idempotent. A header that is present but is no UUID v4 answers `400` `INVALID_IDEMPOTENCY_KEY` in both cases. |
| `keep` | `"PT24H"` | How long a stored answer is kept, as an ISO-8601 duration (`PT24H`, `P7D`). At least one millisecond; a value that does not parse fails the build. |
| `requestFingerprint` | `true` | `false` for a body that holds a secret such as a password: nothing derived from the request is computed or stored, and a repeat of the key replays the stored answer whatever its body is. The price is that a key reused with another body is replayed, not refused. |

```java
@Post("/login")
@Idempotent(requestFingerprint = false, keep = "PT1H")
public static Session login(@Body Credentials credentials) { ... }
```

## Whose key is it

By default the key is scoped to the route, so every caller shares one key space and the answer of the route
must carry nothing private. To scope keys per caller, add an interceptor to the route whose value implements
`IdempotencyScope`:

```java
public record Caller(String user) implements IdempotencyScope {
    @Override public String idempotencyScope() { return "user:" + user; }
}
```

The same key under another scope, or on another route, is another record. At most one interceptor of a route
may produce such a value. Interceptors are described in the [`kekrop-web` reference](../kekrop-web/REFERENCE.md#interceptors).

## Settings

Read from `kekrop.properties` (or the environment, for example `WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS`) with
the prefix `web-idempotency`:

| Key | Default | Meaning |
|---|---|---|
| `web-idempotency.database-name` | empty (the default database) | The name of the `KekropDatabase` that holds the table. A blank value is refused at startup. |
| `web-idempotency.wait-timeout-seconds` | `10` | How long a concurrent repeat waits for the first call (1 to 2147483). |
| `web-idempotency.cleanup-interval-minutes` | `60` | How often the cleanup job runs (at least 1). |

The module creates its table at startup when it is missing: `kekrop_idempotency_key` (the table prefix of the
database, `kekrop_` by default, plus `idempotency_key`). It never changes any other table, and schema
reconciliation never drops this one.

## What it does not do

* **No other database than PostgreSQL.**
* **No effect outside the database is undone.** A mail, an outgoing HTTP call or a write to another named
  `KekropDatabase` is not part of the transaction. If the route fails and the client retries, it happens again.
* **No route that sets a cookie.** A response with `Set-Cookie` is refused: the call answers `500` with the
  code `IDEMPOTENCY_RESPONSE_SET_COOKIE`, everything is rolled back and nothing is stored. The same holds for any
  route whose answer carries a secret such as a token: the answer is stored as it is and replayed to every repeat.
* **No download and no multipart upload.** A route that returns a `DownloadFile` fails the build. A multipart
  `@Body` fails the build unless `requestFingerprint = false`.
* **No call inside a transaction.** The store refuses to run when a database transaction of its database is
  already open on the thread, ordinary or joinable, with a `KekropDatabaseException`, before anything is claimed.
* **No cluster-wide lock.** Every application instance runs the cleanup job; the delete is safe to repeat.

## Not stored

The headers `Set-Cookie`, `Date`, `Content-Length` and the hop-by-hop headers (`Connection`, `Keep-Alive`,
`Proxy-Connection`, `TE`, `Trailer`, `Transfer-Encoding`, `Upgrade`, and every header named in `Connection`) are
not stored and not replayed. Every other header, with repeated values in their order, is.

## Using the store without `@Idempotent`

The generated route code calls `KekropIdempotencyStore`, which you can also call yourself
(`KekropIdempotencyModule.store().execute(...)`). See the Javadoc of `KekropIdempotencyStore` and of
`IdempotentResponse` for the arguments and results.
