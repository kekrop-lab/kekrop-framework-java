### WEB-CORE-BODY-1 — A non-multipart request body is capped at the route's own limit or else the configured one, before or while it is read
- **kind:** req
- **depends:** WEB-CORE-ROUTE-4, WEB-CORE-DISPATCH-9, WEB-CORE-DISPATCH-14

The effective limit is the matched route's `maxBodySizeBytes` if it has one (WEB-CORE-ROUTE-4), else `KekropWebConfig#maxBodySizeBytes()`, resolved once in `RequestDispatchHandler#buildRequest` and never re-derived elsewhere. A request whose declared `Content-Length` (Jetty's `Request#getLength()`, `-1` when unknown or chunked) is above the limit is refused with `KekropPayloadTooLargeException` before a single body byte is read; a request with no declared length gets a body wrapped in `BodySizeLimitInputStream`, which throws the same exception the instant the running total delivered crosses the limit. A body at exactly the limit is accepted. A per-route limit wins over the global one in both directions (wider than a tiny global cap, narrower than a generous one). The refusal answers `413` with code `CONTENT_TOO_LARGE` (WEB-CORE-DISPATCH-9); a refusal made before the body is read carries `Connection: close` (WEB-CORE-DISPATCH-14).

### WEB-CORE-BODY-2 — A multipart body passes through unchanged and the cap never applies to it
- **kind:** req
- **depends:** WEB-CORE-MULTIPART-3

A request whose `Content-Type` media type (the part before any `;`, ignoring case) is `multipart/form-data` is passed through untouched: `MultipartParser` enforces its own, independently configured per-file and per-request upload limits while streaming (WEB-CORE-MULTIPART-3). The cap is deliberately scoped to every other (non-multipart) request body.

### WEB-CORE-BODY-3 — A non-multipart request body throws as soon as the running total of bytes read exceeds the limit
- **kind:** req

The body is counted as it is read, and `KekropPayloadTooLargeException` (`Request body exceeds the configured maximum request body size of <limit> bytes.`) is thrown the moment the total exceeds the limit; a body of exactly the limit is read in full and an empty body never trips. It applies the "fail while streaming" discipline `MultipartParser` already uses to every other request body.

### WEB-CORE-BODY-4 — The cap is a second line of defence behind a proxy's own limit and is enforced entirely in this module
- **kind:** info
- **depends:** WEB-CORE-ROUTE-10, WEB-BODY-10, WEB-HANDLER-MAXBODYSIZE-2

It never assumes a proxy `client_max_body_size` exists. Enforcement lives in `RequestDispatchHandler#buildRequest` and the stream wrapper, never in generated code. The per-route value is an optional last argument of `RouteTable.Builder#route(...)`, carried through `RouteTable` like `bodyDropped` and the bindings and never interpreted by the table (the `route` package has no dependency on `KekropWebConfig`, WEB-CORE-ROUTE-10); the `@MaxBodySize` annotation and its build-time resolution into this argument are WEB-BODY-10 and WEB-HANDLER-MAXBODYSIZE-2.

### WEB-CORE-BODY-5 — The dispatch handler catches KekropPayloadTooLargeException itself because a route with only a non-multipart body has no generated catch
- **kind:** info
- **depends:** WEB-CORE-DISPATCH-9

`kekrop-web-handler`'s generated dispatcher adds a catch for this exception only when the route also binds a multipart body. Without this class's own catch, a body-cap violation on a route with a plain `@Body` (the common case the cap targets) would fall through to the generic `500` instead of the `413` the cap promises, because the exception, thrown from `buildRequest` before the handler runs or from the stream wrapper mid-read, has no generated catch to be recognized by. `MultipartParser`'s own `413` is unaffected: generated code already catches it on a multipart route, so this class's catch is reached only for a genuinely uncaught one.

### WEB-CORE-BODY-6 — A request body read slower than the minimum data rate is cut off with 408, or the connection is aborted once the response is committed
- **kind:** req
- **depends:** WEB-CORE-BODY-1, WEB-CORE-BODY-2, WEB-CORE-MULTIPART-2, WEB-CORE-MULTIPART-3, WEB-CORE-CONFIG-6, WEB-CORE-CONFIG-9

`KekropWebConfig#minRequestDataRateBytesPerSecond()` (key `web.min-request-data-rate-bytes-per-second`) defaults to `1024` bytes per second; `0` disables the check; a negative value is rejected (WEB-CORE-CONFIG-6). It applies to every request body read, the non-multipart body (WEB-CORE-BODY-1) and the multipart body (WEB-CORE-BODY-2, WEB-CORE-MULTIPART-3). The rate is measured from the first body read and judged only once at least one second of reading has passed. A client whose average rate falls below the minimum is cut off: when the response is not yet committed the answer is the framework's `ProblemDetails` with status `408`, code `REQUEST_TIMEOUT` and `Connection: close`; when it is committed the connection is closed. The `408` answers only this violation: a connector idle timeout, with the check on or off, is not a `408`, and on a multipart route a rate violation is the `408` instead of the `400` of WEB-CORE-MULTIPART-2. A client at or above the minimum is never cut.

### WEB-CORE-BODY-7 — The minimum data rate bounds a trickled body because the connector idle timeout restarts on every read, and no total deadline is used
- **kind:** info
- **depends:** WEB-CORE-BODY-6, WEB-CORE-SERVER-8

Without a minimum rate, a client sending one byte just inside each idle-timeout window (WEB-CORE-SERVER-8) would hold a connection and a request thread for about the body limit times `idleTimeoutSeconds`. The time bound is the body size divided by the configured rate. A total deadline for the body is deliberately not used, because it would cut honest large uploads on slow networks (WEB-CORE-BODY-6). The rate is measured and judged by the framework's own handler; neither `HttpConfiguration#setMinRequestDataRate` nor `StatisticsHandler.MinimumDataRateHandler` is used. The one-second grace means a small body read just after the headers is never cut.

### WEB-CORE-BODY-8 — KekropBodyRateTooLowException and KekropPayloadTooLargeException live in the multipart package because MultipartParser must recognise them
- **kind:** info
- **depends:** WEB-CORE-BODY-5, WEB-CORE-BODY-6

Both exceptions describe a failed request body read in general, not only a multipart one, yet they sit in `org.kekrop.web.core.multipart`. The reason is the read path: `MultipartParser` reads the body, throws `KekropPayloadTooLargeException` itself when an upload limit is crossed (WEB-CORE-BODY-5), and must recognise `KekropBodyRateTooLowException` in a read failure so that it rethrows it as an `UncheckedIOException` (the rate exception stays in the cause chain) instead of turning it into the `400` parse failure it raises for any other read failure (WEB-CORE-BODY-6). Both types are therefore placed beside the parser.
