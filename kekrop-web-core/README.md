# `kekrop-web-core`: the server behind `kekrop-web`

The runtime that the generated code calls: Jetty 12 for HTTP and WebSocket, Jackson for JSON, routing, value
parsing, RFC 7807 error bodies, CORS, multipart upload and download, the generated API documents and the startup of
the server. It is the one dependency you add for the web feature; it brings the annotations (`kekrop-web`) with it.
Everything you need to write and configure routes is in the [`kekrop-web` README](../kekrop-web/README.md).

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-web-core</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

Together with `kekrop-maven-plugin`, as shown in the [`kekrop-web` README](../kekrop-web/README.md#add-it-to-your-build).
All Kekrop modules and the plugin must have the same version.

## The shortest working example

```java
public static void main(String[] args) {
    KekropLifecycle.start();    // opens the port (8080) once every other module has started
}
```

To start the server by hand, without the lifecycle, or on a port chosen by the system:

```java
try (KekropWeb web = KekropWeb.start(KekropWebConfig.builder().port(0).build())) {
    // the server runs until close()
}
```

Build a `KekropWebConfig` with `builder()`: it sets only what differs from the defaults and is checked the same way
as the canonical constructor, which gains a parameter whenever the record gains a member.

## Annotations

None. The annotations are in [`kekrop-web`](../kekrop-web/README.md#annotations).

## Settings

The `web.*` keys of `kekrop.properties` (or the environment): see the table in the
[`kekrop-web` README](../kekrop-web/README.md#settings) and the full list in its
[reference](../kekrop-web/REFERENCE.md#settings).

The server also bounds slow clients with fixed values that have no key: the request line and the header block must
arrive within 20 seconds of the first byte (else the connection is closed with no answer), and unread request content
after a `Connection: close` answer is discarded for at most 30 seconds. A body that arrives slower than
`web.min-request-data-rate-bytes-per-second` answers `408 REQUEST_TIMEOUT`.

## What it does not do

* **No Jetty type in your code.** `KekropWebRequest`, `KekropWebResponse` and `KekropSocketConnection` hold none, so
  they can be tested without a server.
* **No other HTTP server.** There is no swappable server backend.
* **No lookups by name at run time.** It never loads your controller or exception classes; every exception mapping
  is decided by the generated code at build time.
* **No database.** It must not depend on any `kekrop-database*` module: the web and database features stay
  independent, and a module that reacts to another feature uses the lifecycle's `started()` step instead.

## Reference

* **Lifecycle.** `KekropWebModule` is a `KekropModule`, found by `ServiceLoader` as soon as this jar is on the
  classpath. `init()` reads the settings (a `KekropWebConfig` in the registry wins, otherwise `kekrop.properties`
  and the environment) and builds the server without opening the port. `started()` opens the port, after every
  other module has started. `stopping()` stops the server (the port is closed and no handler thread runs when it
  returns; answers in flight are aborted), before any module's `shutdown()`, so a handler never meets a released
  database. Starting by hand and through the lifecycle can coexist; whichever binds the same port second fails and
  names the port.
* **JSON.** `KekropJson` reads and writes with Jackson. Scalars are read strictly (no coercion). An enum is written
  and read by its code (`@Code`, else the Java name), only from a JSON string, never from a number. A `@Variants`
  union is read by its discriminator, and a `@Variant` record is written with the discriminator first. A malformed
  union that reaches the mapper fails with an `IllegalStateException`. `KekropJson.readValue(byte[] json, String
  canonicalType)` reads a body into a type given in canonical form (`java.util.List<com.example.Item>`), keeping
  every type argument, which the generated code uses for a `List<Dto>` body.
* **Error bodies.** `ProblemDetails` writes the RFC 7807 answers. A returned refusal (`Outcome.refuse(...)`) is
  written as `application/problem+json` with `status`, `title`, `detail`, `code`, then one member per component of
  the refusal record. A status outside `400` to `499`, or a blank code, is refused with `IllegalArgumentException`,
  and a `null` or blank `detail` answers a generic `500`.
* **Readiness and metrics.** See [Readiness and metrics](../kekrop-web/REFERENCE.md#readiness-and-metrics).
