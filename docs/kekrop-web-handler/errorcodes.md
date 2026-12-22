### WEB-HANDLER-ERRORCODES-1 — A mapped-status response carries the closest @ErrorCode found on the thrown class or its ancestors
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-9

The generated catch clause writes the closest `@ErrorCode` found on the thrown class or its superclass chain as the `code` of the problem, the same closest-annotation-wins walk used for the status code. The resolution is shared by the HTTP and the socket generators, never re-derived per generator.

### WEB-HANDLER-ERRORCODES-2 — An @ErrorCode value that is not UPPER_SNAKE fails the build, naming the declaring class
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-1

The accepted format is `[A-Z][A-Z0-9_]*`, the pattern `KekropViolation` enforces at construction. The check runs the instant the value is resolved, and `resolveFailureCodes` resolves it for every declared throwable of a route, so a malformed `@ErrorCode` anywhere in a route's reachable set fails the build and not a later generation step.

### WEB-HANDLER-ERRORCODES-3 — Without an @ErrorCode the code is derived from the status
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-1

`statusDerivedErrorCode` returns, checked first, `INTERNAL_ERROR` for any `5xx` (an explicit `@StatusCode(500..599)` on a consumer exception included); otherwise the RFC 9110 section 15 reason phrase in `UPPER_SNAKE` for a status its table recognizes, for example `FORBIDDEN` for 403; otherwise `HTTP_<status>`. An explicit `@ErrorCode` on a `5xx` exception is still honoured, since `resolveErrorCode` always runs first. This is the one place the status-to-code fallback is defined.

### WEB-HANDLER-ERRORCODES-4 — A 5xx catch never carries the exception's message or its errors
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ERRORHEADERS-3

A dedicated `5xx` catch is reachable for an explicit `@StatusCode(5xx)` (and, with WEB-HANDLER-ERRORHEADERS-3, for a `KekropWebException` resolving to 500). It writes the fixed detail "An unexpected error occurred." and no `errors`. Every other resolved status uses the exception's own message and its `errors`. A 5xx never carries `errors()` or the message.

### WEB-HANDLER-ERRORCODES-5 — errors() is called only when the caught type is a KekropWebException, otherwise the list is empty
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-4

`RouteTableBuilder.isSubtypeOf` decides at generation time. A declared exception recognized through `@StatusCode` and `@ErrorCode` alone need not extend `KekropWebException` (a fixture is a plain `RuntimeException` carrying only `@StatusCode`), which is merely the one type that happens to declare `errors()`. `DispatcherGenerator.errorsExpressionFor` (reused by the socket half) emits `Collections.emptyList()` otherwise.

### WEB-HANDLER-ERRORCODES-6 — The three framework parse exceptions each get their own catch, ahead of every other catch clause
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-1, WEB-HANDLER-DISPATCHER-11

`KekropValueParseException`, `KekropJsonParseException` and `KekropMultipartParseException` are `KekropBadRequestException` subtypes thrown by the framework's own binding and never declared by the route; each carries `@ErrorCode("MALFORMED_REQUEST")`, distinct from the `BAD_REQUEST` of the base. `DispatcherGenerator.buildHandlerClass` adds the value-parse catch when the route binds a `PATH`, `QUERY`, `HEADER` or `COOKIE` parameter, the JSON-parse catch for a non-multipart `@Body` and the multipart-parse catch for a multipart one, each skipped when the route method already declares that exact type. `SocketDispatcherGenerator.buildOnConnectMethod` adds the value-parse one only, since a connect carries no `@Body`.

### WEB-HANDLER-ERRORCODES-7 — A malformed JSON body or malformed multipart framing answers 400 MALFORMED_REQUEST
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-6, WEB-HANDLER-FAILURECODES-4

The route model's `400` (WEB-HANDLER-FAILURECODES-4) is answered with the code `MALFORMED_REQUEST`, never `BAD_REQUEST`, which is the code of a `KekropBadRequestException` a route or interceptor throws itself.

### WEB-HANDLER-ERRORCODES-8 — A subtype catch must precede every supertype catch because the JVM takes the first assignable clause
- **kind:** info
- **depends:** WEB-HANDLER-ERRORCODES-6

A catch placed after a matching supertype clause is unreachable dead code silently handled by the broader clause. The dedicated parse catches therefore come strictly before every possible `KekropBadRequestException` clause, including one the route's `throws` clause declares explicitly.
