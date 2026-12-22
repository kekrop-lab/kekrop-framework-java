### WEB-CORE-DISPATCH-1 — An HTTP method outside the seven verbs is an ordinary 404
- **kind:** req

`RequestDispatchHandler` answers a request whose method is not one of `HttpVerb` with `404` and a `ProblemDetails` body (`No route accepts the HTTP method '<method>'.`, content type `application/problem+json; charset=UTF-8`): no route could ever exist for it, so no further status is invented for it.

### WEB-CORE-DISPATCH-2 — RouteMatch.OptionsHandled is answered 204 with a sorted Allow header and no body
- **kind:** req
- **depends:** WEB-CORE-ROUTE-5

The `Allow` value is the allowed verbs' names sorted alphabetically and joined by `, `, the set the route table already computed (WEB-CORE-ROUTE-5).

### WEB-CORE-DISPATCH-3 — MethodNotAllowed is answered 405 with Allow and NotFound 404, each with a problem body
- **kind:** req

`MethodNotAllowed`: status `405`, the same sorted `Allow` header and a `ProblemDetails` body (`The '<method>' method is not allowed for this path.`) naming the rejected verb. `NotFound`: status `404` and a `ProblemDetails` body (`No route matches '<path>'.`). Both use content type `application/problem+json; charset=UTF-8`. These cases honour `RouteMatch`'s own outcomes rather than re-deciding them.

### WEB-CORE-DISPATCH-4 — Any exception a handler lets escape becomes a generic 500 that leaks nothing, logged in full
- **kind:** req

The handler's exception is caught, logged through `KekropLogger#warn` (`Unhandled <SimpleClassName> dispatching <VERB> <path>:` followed by the stack trace, rendered into the message text because `KekropLogger` takes no `Throwable`) and, if the response was not already written, answered with `ProblemDetails.internalServerError()`; a response already written can never be un-sent. There is never a per-type lookup, because `@StatusCode` is `CLASS`-retained and the runtime never reads it ("the runtime never reads this annotation directly"): a generated dispatcher recognizes the exception types it was built against and writes its own mapped response before returning, so anything that still reaches this class is by construction one nothing recognized.

### WEB-CORE-DISPATCH-5 — A LinkageError raised inside a handler is caught by name, answered as the same generic 500, logged and access-logged
- **kind:** req

Both catch clauses are `catch (Exception | LinkageError failure)`. A `NoSuchMethodError`, `NoClassDefFoundError`, `IncompatibleClassChangeError` or `VerifyError` (the whole codegen-mismatch family, all `LinkageError` subtypes) from a mismatched generated dispatcher is answered `500` with the generic body, without the exception's message or stack trace reaching the client; the `warn` line names the throwable's simple class name; and the access-log line is written exactly as for any other request, whether or not the response had already been written. `OutOfMemoryError` and `StackOverflowError`, being `VirtualMachineError`s (a branch of `Error` disjoint from `LinkageError`), are not caught: catching `Throwable` would report a dying JVM to the client as an ordinary `500`.

### WEB-CORE-DISPATCH-6 — A failure on any direct-response path falls back to a hard-coded 500 body that touches neither KekropJson nor ProblemDetails
- **kind:** req

`handle(...)` itself is wrapped in an outer `try` with the same `Exception | LinkageError` clause: the direct-response paths (`OPTIONS`, `405`, `404` and the unrecognized verb) build a `ProblemDetails` body from request-derived data through `KekropJson`, a low-probability but real failure nothing else catches. The outer fallback writes the byte-literal body `{"status":500,"title":"Internal Server Error","detail":"An unexpected error occurred.","code":"INTERNAL_ERROR"}` with status `500` and the problem content type, never calling `KekropJson` or `ProblemDetails` again, since doing so on an already-failing path risks repeating the failure being recovered from. This outer catch also observes the pathological case of the inner `writeProblem` fallback throwing in turn.

### WEB-CORE-DISPATCH-7 — The two nested try and catch blocks are both load-bearing
- **kind:** info

The inner block around the handler call is the expected path (a handler letting an exception escape is the routine "nothing recognized it" case); the outer block around `handle` covers every direct-response path. They are not redundant.

### WEB-CORE-DISPATCH-9 — A KekropPayloadTooLargeException escaping the handler or the request build is a 413 with the exception's message and code CONTENT_TOO_LARGE
- **kind:** req
- **depends:** WEB-CORE-METRICS-5, WEB-CORE-DISPATCH-4, WEB-CORE-BODY-5, WEB-CORE-DISPATCH-14

`RequestDispatchHandler#dispatch` gives `KekropPayloadTooLargeException` its own catch ahead of the generic fallback: it logs a `warn`, increments the rejection counter (WEB-CORE-METRICS-5) and, if the response was not already written, writes `ProblemDetails.of(413, "Payload Too Large", <message>, "CONTENT_TOO_LARGE")`, which carries `Connection: close` when the body is not fully read (WEB-CORE-DISPATCH-14). This is a narrow exception to WEB-CORE-DISPATCH-4's "nothing to look up at runtime", not a contradiction: the type is concrete and statically known to this module and is caught by name with no reflection (WEB-CORE-BODY-5).

### WEB-CORE-DISPATCH-10 — One access-log line is written per request, with the resolved client address, when the access log is enabled
- **kind:** req
- **depends:** WEB-CORE-PROXY-3

The line is `<METHOD> <path> -> <status> (<n.nnn> ms) [client: <address>]`, written through `KekropLogger#info` from the response's completion callback (succeeded or failed) for every response this class answers, matched route or not, an error response or a directly answered one; nothing at all when `accessLogEnabled` is `false`. At `DETAILED` level the prefix is followed by `[Referer: <value>]` and `[User-Agent: <value>]` tokens, each only when the request carried that header. A failed write appends `[write failed: <cause>]`. The `<address>` is the resolved client address (the socket peer unless a trusted proxy supplied another, WEB-CORE-PROXY-3), shown at `BASIC` too.

### WEB-CORE-DISPATCH-11 — The access-log callback is the one place status and duration are both knowable and the client address starts as the socket peer
- **kind:** info
- **depends:** WEB-CORE-DISPATCH-10

`handle` resolves the client once, before any direct-response path or `buildRequest`, and threads the same resolution into the request and onto the access-log callback, never a second resolver call. The callback's client-address field starts as the raw socket peer, supplied at construction before the resolution runs, so a request answered directly with no `KekropWebRequest` ever built still logs a real address, never a missing or placeholder one (the same "safe default, updated once mid-request" shape as the metrics route tag). The WebSocket half has no per-message access log, so this class's address logging does not reach `SocketDispatchHandler`.

### WEB-CORE-DISPATCH-12 — A response cookie is written with Secure only when the cookie asks for it and the server does not relax it
- **kind:** req
- **depends:** WEB-CORE-PROXY-13, WEB-RESPONSE-12, WEB-RESPONSE-13

The Jetty cookie carries `HttpOnly` and `SameSite` exactly as built, and `Secure` equals `cookie.secure() && !config.secureCookiesRelaxed()`. A cookie built with `secure(false)` is therefore never Secure whatever the flag; every default-built cookie is Secure unless `web.secure-cookies-relaxed` is `true`. The resolved scheme feeds nothing here (WEB-CORE-PROXY-13). A cookie whose name or value Jetty refuses is not written (WEB-RESPONSE-13).

### WEB-CORE-DISPATCH-13 — A malformed percent-encoded query string is the request's fault and answers 400 with code MALFORMED_REQUEST
- **kind:** req
- **depends:** WEB-CORE-DISPATCH-4, WEB-CORE-EXCEPTION-4

A request such as `?name=%ZZ`, whose query string carries a malformed percent-encoding, answers `400` with `application/problem+json` and code `MALFORMED_REQUEST`, through the same bad-request family as the other parse faults (WEB-CORE-EXCEPTION-4), raised as the final `KekropQueryStringParseException`; the failure is not an unhandled Jetty failure and not a `500`. Only the decoding failure of the query string is mapped so: a genuine server-side failure while extracting the request still answers the generic `500`, and a well-formed query string is unaffected. The `400` carries a fixed detail, "The query string is not validly percent-encoded.", that echoes no client bytes (neither the raw query string nor any token of it), and the server log line for this failure carries no raw query string either.

### WEB-CORE-DISPATCH-14 — A response written while the request body is not fully read carries Connection: close
- **kind:** req
- **depends:** WEB-CORE-BODY-1, WEB-CORE-DISPATCH-9

Every response `RequestDispatchHandler` writes (the matched handler's own, the `404`, `405`, `413` and preflight answers) carries `Connection: close` when, at the moment the response is committed, the request body is not fully read; the header is set before the commit, so it is always sent. A body counts as fully read when it reached end-of-stream or delivered its declared `Content-Length`; a request with no body (no `Content-Length` above zero and no `Transfer-Encoding`) counts as read from the start. A request whose body was fully read stays persistent and the response gains no `Connection` header. Why: the server closes a connection whose request body is unread once the response completes, and a keep-alive client not told so would reuse it (RFC 9112 section 9.6).

### WEB-CORE-DISPATCH-15 — A present cookie path and maxAge are written as Path and Max-Age, and the written header carries an Expires companion
- **kind:** req
- **depends:** WEB-CORE-DISPATCH-12, WEB-RESPONSE-14, WEB-RESPONSE-15

`RequestDispatchHandler` carries a present `ResponseCookie.path()` into the `Set-Cookie` header as `Path=<path>` and a present `maxAge()` as `Max-Age=<whole seconds>`, beside `HttpOnly`, `Secure` and `SameSite`. An absent path or maxAge writes no such attribute. `Max-Age=0` is written for `Duration.ZERO`. Jetty writes `Expires=<date>` together with every `Max-Age` (the epoch date for `Max-Age=0`) and the runtime does not suppress it, so the written header carries `Expires` alongside `Max-Age`; a client gives `Max-Age` precedence (RFC 6265 section 5.3). A cookie without maxAge carries no `Expires`. `Secure` handling is unchanged (WEB-CORE-DISPATCH-12).

### WEB-CORE-DISPATCH-16 — A present cookie path that is not an RFC 6265 path-value is refused at write time and the cookie is never sent
- **kind:** req
- **depends:** WEB-CORE-DISPATCH-4, WEB-CORE-DISPATCH-15, WEB-RESPONSE-13, WEB-RESPONSE-14

Jetty appends the path to the header verbatim, so the runtime validates it before writing. A present path is refused when it does not start with `/`, or contains `;`, whitespace, a control character (0x00 to 0x1F, 0x7F) or a non-ASCII character. A refused path is handled exactly like an invalid name or value (WEB-RESPONSE-13): the response carries no `Set-Cookie` header for that cookie and the request answers the generic `500` of WEB-CORE-DISPATCH-4, logged in full. A valid path (for example `/` or `/auth/refresh`) is written unchanged.

### WEB-CORE-DISPATCH-17 — After a Connection: close response the server drains the unread request content before closing
- **kind:** req
- **depends:** WEB-CORE-DISPATCH-14, WEB-CORE-SERVER-8

After a response that WEB-CORE-DISPATCH-14 marks `Connection: close`, the server reads and discards the unread request content before closing the connection. The drain ends at the first of: end-of-content, the bound of 2 MiB, the connector's idle timeout between reads (WEB-CORE-SERVER-8), or the total deadline of 30 seconds from the start of the drain. The bound is checked per read chunk: the first chunk reaching 2 MiB ends the drain. Past the bound, the timeout or the deadline the connection closes with bytes unread; the peer may reset it, losing the response. The bound and the deadline are fixed: no configuration key. A request fully read or without content is not drained. The recorded duration (access log, metrics) excludes the drain: both are written when the response completes. Why: a close with unread data makes the peer reset the connection (RFC 9112 section 9.6); the deadline stops a client trickling a byte per idle-timeout window from holding it for bound times idle timeout.
