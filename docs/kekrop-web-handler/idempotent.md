### WEB-HANDLER-IDEMPOTENT-1 — @Idempotent on anything but a route method whose every verb is @Post, @Put or @Patch fails the build
- **kind:** req
- **depends:** WEB-IDEMPOTENT-1, WEB-HANDLER-ROUTETABLE-13, WEB-HANDLER-OPENAPI-18

The build fails, naming the controller and the method, when `@Idempotent` sits on a method that has no verb annotation, or that has any verb annotation other than `@Post`, `@Put` or `@Patch`; a method carrying `@Post` and `@Get` fails because of its `@Get` occurrence, since each occurrence is a route (WEB-HANDLER-ROUTETABLE-13). `@Idempotent` on a controller type is refused by its own `METHOD` target (WEB-IDEMPOTENT-1). The failure is a `RouteTableException`, like the other route-model errors, and no dispatcher is generated for the controller.

### WEB-HANDLER-IDEMPOTENT-2 — A keep that is not a positive ISO-8601 duration of at least one millisecond fails the build, and an absent keep is 24 hours
- **kind:** req
- **depends:** WEB-IDEMPOTENT-1, WEB-IDEMPOTENCY-EXECUTE-8

The `keep` string is read at build time in the form `java.time.Duration.parse` accepts (days, hours, minutes and seconds; no years or months, so `PT24H` and `P365D` pass and `P1M` does not). A string that does not parse, a zero or negative duration, a duration below one millisecond, or one longer than the store accepts (WEB-IDEMPOTENCY-EXECUTE-8, measured in milliseconds) fails the build with a message naming the controller, the method and the offending value. An `@Idempotent` that omits `keep` keeps `PT24H`.

### WEB-HANDLER-IDEMPOTENT-3 — An @Idempotent route in an application without kekrop-web-idempotency fails the build naming that module
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-CLASSPATH-2

The generator resolves the store type `org.kekrop.web.idempotency.KekropIdempotencyStore` through the classpath resolver the build gives it, never by a dependency of its own (WEB-HANDLER-CLASSPATH-2). When it does not resolve, the build fails once per route naming the controller, the method and the missing module `kekrop-web-idempotency`, so the build never produces a dispatcher that fails at class loading.

### WEB-HANDLER-IDEMPOTENT-4 — The scope of a key is the value of the one interceptor whose produced type implements IdempotencyScope, and the route itself when none does
- **kind:** req
- **depends:** WEB-IDEMPOTENT-2, WEB-HANDLER-INTERCEPTORS-6, WEB-HANDLER-INTERCEPTORS-12, WEB-HANDLER-ANCESTRY-1, WEB-HANDLER-IDEMPOTENT-5

Among the interceptors of the route (class, method and parameter placements alike, WEB-HANDLER-INTERCEPTORS-6) the generator checks, structurally and with no reflection, whether the produced type `T` is `IdempotencyScope` or has it among its superclasses and super-interfaces. The scope passed to the store is `idempotencyScope()` of the value that interceptor produced (WEB-HANDLER-INTERCEPTORS-12), whichever placement it has. With no such interceptor the scope is the route id (WEB-HANDLER-IDEMPOTENT-5). Two interceptors of one route whose produced types both implement it fail the build naming both. An interceptor that produces nothing or whose type cannot be read contributes no scope.

### WEB-HANDLER-IDEMPOTENT-5 — The route id is the upper-case verb, one space and the joined path template as declared
- **kind:** req
- **depends:** WEB-ROUTE-5, WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-8

The route id passed to the store is `POST /orders/{id}` in form: the verb of the route occurrence, a single space, and the controller prefix joined with the route path by the normalized joining of WEB-ROUTE-5, a template segment kept as written and not replaced by a request value. A method served under two paths or two verbs has one route id per occurrence. The concrete request target is a separate value (WEB-HANDLER-IDEMPOTENT-8).

### WEB-HANDLER-IDEMPOTENT-6 — A malformed Idempotency-Key header is refused with 400 and the code INVALID_IDEMPOTENCY_KEY
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-1, WEB-CORE-PROBLEM-3, WEB-CORE-REQUEST-12

The dispatcher reads the whole field value of `Idempotency-Key` (WEB-CORE-REQUEST-12). A present value, an empty one included, that is not a UUID of version 4 and the RFC 4122 variant in its 8-4-4-4-12 hexadecimal form, either letter case, is answered with a problem of status `400` and code `INVALID_IDEMPOTENCY_KEY` through `ProblemDetails.of` (WEB-CORE-PROBLEM-3). A version 1 UUID, a text that is no UUID and a header sent on several lines are all refused. The route does not run and the store is not called.

### WEB-HANDLER-IDEMPOTENT-7 — A missing key is refused with 400 and IDEMPOTENCY_KEY_REQUIRED when required is true and runs the route unchanged when it is false
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-6

When the `Idempotency-Key` header is absent: with `required = true` the answer is a problem of status `400` and code `IDEMPOTENCY_KEY_REQUIRED`, the route not run; with `required = false` the route runs exactly as without `@Idempotent`, so the store is not called, nothing is captured and the response carries no `Idempotent-Replayed` header. The check of a present value (WEB-HANDLER-IDEMPOTENT-6) applies under both settings.

### WEB-HANDLER-IDEMPOTENT-8 — With the request fingerprint on, the raw body bytes are read once from the capped stream, the target comes from the request, and both go to the store
- **kind:** req
- **depends:** WEB-HANDLER-MAXBODYSIZE-1, WEB-CORE-REQUEST-15, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-HANDLER-IDEMPOTENT-9, WEB-HANDLER-IDEMPOTENT-16

The dispatcher of an `@Idempotent` route with `requestFingerprint = true`, the default (WEB-HANDLER-IDEMPOTENT-16), reads the request body to its end once, within the body cap that applies to the route (WEB-HANDLER-MAXBODYSIZE-1), and binds a `@Body` parameter from those same bytes, so the bytes fingerprinted are the bytes the route parsed. The target handed to the store is `target()` of the request (WEB-CORE-REQUEST-15) and the body is empty when the request has none (WEB-IDEMPOTENCY-FINGERPRINT-1). Both go to the execute call of WEB-HANDLER-IDEMPOTENT-9.

### WEB-HANDLER-IDEMPOTENT-9 — The route runs inside the store's execute call against a capture, and what the call returns is what is sent
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-4, WEB-HANDLER-IDEMPOTENT-5, WEB-HANDLER-DISPATCHER-2, WEB-CORE-CAPTURE-1, WEB-CORE-CAPTURE-3, WEB-CORE-CAPTURE-5, WEB-IDEMPOTENCY-EXECUTE-10, WEB-IDEMPOTENCY-MODULE-1, WEB-HANDLER-IDEMPOTENT-17

With a valid key the dispatcher takes the store from `KekropIdempotencyModule.store()` (WEB-IDEMPOTENCY-MODULE-1) and calls its execute operation with the route id, the scope, the key, `keep`, the target and the body (the fingerprinted call of `requestFingerprint = true`, the default; with it `false` the call is the form without target and body, WEB-HANDLER-IDEMPOTENT-17) and a route invocation that runs the route and writes its response, status, headers, cookies and body, to a `ResponseCapture` (WEB-CORE-CAPTURE-1), then hands the captured status, body and headers on. The real response is then written with `writeStored` (WEB-CORE-CAPTURE-5) from the result of the call, never from the capture, so the bytes stored are the bytes sent, a first call and a replay alike. A result with `replayed()` true adds the header `Idempotent-Replayed: true` after the stored headers; a fresh run does not carry it.

### WEB-HANDLER-IDEMPOTENT-10 — The store's three refusals are answered as problems with their own status and code, as if declared in the route's throws clause
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-9, WEB-HANDLER-DISPATCHER-9, WEB-HANDLER-DISPATCHER-10, WEB-HANDLER-ERRORCODES-4, WEB-IDEMPOTENCY-WAIT-5, WEB-IDEMPOTENCY-FINGERPRINT-6, WEB-IDEMPOTENCY-HEADERS-5

The dispatcher of an `@Idempotent` route catches `KekropIdempotencyInProgressException` (`409`, `IDEMPOTENCY_KEY_IN_PROGRESS`), `KekropIdempotencyKeyReusedException` (`422`, `IDEMPOTENCY_KEY_REUSED`) and `KekropIdempotencyCookieException` (`500`, `IDEMPOTENCY_RESPONSE_SET_COOKIE`) by name, with the status and code each carries, and writes the problem like any mapped exception (WEB-HANDLER-DISPATCHER-9). The `500` carries no message (WEB-HANDLER-ERRORCODES-4). A route that sets a cookie therefore answers `500` and creates nothing, the store having rolled back.

### WEB-HANDLER-IDEMPOTENT-11 — A route without @Idempotent generates no idempotency handling at all
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-DISPATCHER-2

The dispatcher, the registrar and the OpenAPI fragment of a route that does not carry `@Idempotent` do not depend on idempotency in any way: no reference to the store, the capture or the `Idempotency-Key` header, no `Idempotency-Key` parameter or `Idempotent-Replayed` header in the document, and no extra failure code.

### WEB-HANDLER-IDEMPOTENT-13 — An @Idempotent route with the request fingerprint on whose own @Body, or that of one of its interceptors, is multipart fails the build
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-8, WEB-HANDLER-MAXBODYSIZE-3, WEB-HANDLER-IDEMPOTENT-16, WEB-HANDLER-IDEMPOTENT-17

The raw body bytes of the fingerprint (WEB-HANDLER-IDEMPOTENT-8) would mean buffering an upload that is otherwise streamed. A route carrying `@Idempotent` with `requestFingerprint = true`, the default, whose `@Body` is multipart, by the same shape test as WEB-HANDLER-MAXBODYSIZE-3, fails the build with a message naming the controller and the method and saying that an idempotent route takes no multipart body. The same holds when the `before(...)` of any interceptor of the route binds a multipart `@Body`: the interceptor would consume the stream before the bytes are read, so the fingerprint would see an empty or partial body and a different upload under the same key would replay. That build fails with a message naming the interceptor as well. A JSON body or no body is allowed, in the route and in its interceptors. With `requestFingerprint = false` no raw body is read (WEB-HANDLER-IDEMPOTENT-17), so none of these refusals applies and a multipart `@Body` builds.

### WEB-HANDLER-IDEMPOTENT-14 — An @Idempotent route returning a DownloadFile fails the build
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-9, WEB-CORE-CAPTURE-4

A route carrying `@Idempotent` whose return type is `DownloadFile`, bare or as the body type of `Response<DownloadFile>`, fails the build with a message naming the controller and the method and saying that a streamed download cannot be stored. The run-time refusal of WEB-CORE-CAPTURE-4 stays behind it as a guard.

### WEB-HANDLER-IDEMPOTENT-12 — The interceptors run before the key is read, so an interceptor's refusal answers before any key refusal
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-INTERCEPTORS-9

The order inside the one try block of the dispatcher is: the interceptors (WEB-HANDLER-INTERCEPTORS-9), the key checks (WEB-HANDLER-IDEMPOTENT-6), the body read, the execute call. An unauthenticated request meets the interceptor's `401` and never a `400` about its key, and the scope is already known when the store is called.

### WEB-HANDLER-IDEMPOTENT-16 — The requestFingerprint member of @Idempotent is read at build time and an absent member is true
- **kind:** req
- **depends:** WEB-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-2

The generator reads `requestFingerprint` from the `@Idempotent` annotation structurally, with no reflection, as it reads `required` and `keep`. A use that omits the member is read as `true`, and the generated code, the build checks and the OpenAPI output of such a route are the same as those of a route that writes `requestFingerprint = true`.

### WEB-HANDLER-IDEMPOTENT-17 — With requestFingerprint false the dispatcher calls the store's form without target and body and reads no raw body for it
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-16, WEB-HANDLER-IDEMPOTENT-8, WEB-HANDLER-IDEMPOTENT-9, WEB-HANDLER-IDEMPOTENT-10, WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-4, WEB-IDEMPOTENCY-FINGERPRINT-8

The dispatcher of an `@Idempotent` route with `requestFingerprint = false` calls the store's execute operation that takes no target and no body (WEB-IDEMPOTENCY-FINGERPRINT-8) and passes neither. It does not read the request body to its end for a fingerprint (WEB-HANDLER-IDEMPOTENT-8): the body is read only as the route's own `@Body` binding, or that of its interceptors, reads it without `@Idempotent`. The route id, the scope, the key checks, the replay with `Idempotent-Replayed: true`, the capture and the other refusals (WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-10) are those of WEB-HANDLER-IDEMPOTENT-9 and WEB-HANDLER-IDEMPOTENT-4 unchanged.

### WEB-HANDLER-IDEMPOTENT-15 — The build's bounds of the keep equal the store's and must be changed together
- **kind:** info
- **depends:** WEB-HANDLER-IDEMPOTENT-2, WEB-IDEMPOTENCY-EXECUTE-8

The build refuses a keep below one millisecond or beyond what a PostgreSQL `timestamptz` and `interval` can hold (WEB-HANDLER-IDEMPOTENT-2), by the same bounds as the store's own refusal at run time (WEB-IDEMPOTENCY-EXECUTE-8). The handler holds its own copy because it never depends on the store, so a change of the store's bounds is made in both places, or a keep the build accepts is refused when the route first runs.

### WEB-HANDLER-IDEMPOTENT-18 — The multipart refusal names the controller and the method only and does not mention requestFingerprint = false
- **kind:** info
- **depends:** WEB-HANDLER-IDEMPOTENT-13, WEB-IDEMPOTENT-4

The build failure of WEB-HANDLER-IDEMPOTENT-13 carries the controller, the method and the statement that an idempotent route takes no multipart body, and says nothing of the switch that lifts it. That is deliberate: turning the request fingerprint off is a decision with a trade-off (a key reused with another body is replayed, not refused), which WEB-IDEMPOTENT-4 documents, so the message does not suggest it as a quick fix.
