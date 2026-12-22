### WEB-CORE-EXCEPTION-1 — KekropWebCoreException is a concrete unchecked startup and infrastructure failure, unrelated to KekropWebException
- **kind:** req

`org.kekrop.web.core.KekropWebCoreException` extends `RuntimeException`, is not final, offers constructors `(message)` and `(message, @Nullable cause)`, and is not a subtype of `org.kekrop.web.KekropWebException`. It is first thrown by `KekropWebConfig`'s compact constructor.

### WEB-CORE-EXCEPTION-3 — Configuration, route and socket-address registration and document-merge failures are KekropWebCoreExceptions
- **kind:** req

`DuplicateRouteException`, `DuplicatePathVariableException`, `DuplicateSocketAddressException` and `ApiDocumentMergeException` extend `KekropWebCoreException` directly, like `KekropWebConfig`'s own validation failures; each is a defect in how the application is wired or documented, found before or outside request handling, with no HTTP status to map to.

### WEB-CORE-EXCEPTION-4 — A raw value or request body that fails to parse is the request's fault and a 400 with code MALFORMED_REQUEST
- **kind:** req
- **depends:** WEB-CORE-PARSE-6

`KekropValueParseException`, `KekropJsonParseException`, `KekropMultipartParseException` and `KekropQueryStringParseException` (raised only for an undecodable query string, with a fixed message that echoes no client bytes) are final, extend `org.kekrop.web.KekropBadRequestException` and carry `@ErrorCode("MALFORMED_REQUEST")` of their own (resolved by the closest-annotation-wins walk instead of the inherited `BAD_REQUEST`). `KekropMissingValueException`, also final and a `KekropBadRequestException`, deliberately carries no `@ErrorCode` of its own (WEB-CORE-PARSE-6).

### WEB-CORE-EXCEPTION-5 — A JSON write failure is the server's own fault and an unmapped RuntimeException that falls to 500, while 413 and 415 are KekropWebExceptions
- **kind:** req

`KekropJsonWriteException` is final and extends plain `RuntimeException`, never a `KekropWebException`, so it falls through the "no `@StatusCode` anywhere in the hierarchy yields 500" rule. `KekropPayloadTooLargeException` (`@StatusCode(413)`, `@ErrorCode("CONTENT_TOO_LARGE")`) and `KekropUnsupportedMediaTypeException` (`@StatusCode(415)`, `@ErrorCode("UNSUPPORTED_MEDIA_TYPE")`) are final subclasses of `KekropWebException` with constructors `(message)` and `(message, @Nullable cause)`; they declare the annotations directly because `kekrop-web` ships no ready-made 413 or 415.

### WEB-CORE-EXCEPTION-7 — The exceptions carry their structured data so a caller never parses a message back apart
- **kind:** info

`KekropValueParseException` carries the parameter name, the expected type, the reason and the allowed values; `KekropMissingValueException` the parameter name; `KekropJsonParseException` the target type; `KekropJsonWriteException` the target type in its message and its cause.
