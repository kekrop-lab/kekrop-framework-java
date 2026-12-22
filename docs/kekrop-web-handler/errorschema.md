### WEB-HANDLER-ERRORSCHEMA-1 — A thrown-exception error response documents status, title, detail and a code, and errors on every non-5xx response only
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-15

`problemDetailsSchema` documents the RFC 7807 shape (`status`, `title`, `detail`) with `code`, always present, and `errors` on every response whose status is not in `500..599`. A response with a 5xx status documents `code` only, because a 5xx never carries violations. The body of a returned refusal is not this shape: it has its own schema without `errors` (WEB-HANDLER-OUTCOME-15).

### WEB-HANDLER-ERRORSCHEMA-2 — A violation item documents code, field, in and allowed, all optional, with no enum on code or field
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-1

`errors[].code` and `errors[].field` are plain strings: a violation's code is an application's own business-rule vocabulary and is never mechanically enumerable, unlike a response-level code. `in` is a string with the enum `query`, `header`, `cookie`; `allowed` is an array of strings; none is a required property, because each is omitted from a body when absent.

### WEB-HANDLER-ERRORSCHEMA-3 — The enum of possible codes of a response is derived by the resolvers the dispatcher uses
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-1, WEB-HANDLER-ERRORCODES-1, WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-7, WEB-HANDLER-VARIANTS-10, WEB-HANDLER-OUTCOME-14

For a non-5xx status, `resolveResponseErrorCodes` takes, for every type in the route's own `throws` clause whose resolved status matches, its `@ErrorCode` or the status-derived fallback, and adds the framework's own mechanically thrown codes, restated from the conditions the dispatcher ties them to, so the enum never names a code the dispatcher could not emit: `400` gains `MALFORMED_REQUEST` and `BAD_REQUEST` when the route declares an `@Body`; `404` gains `NOT_FOUND` when it binds a non-`String` path member; `408` gains `REQUEST_TIMEOUT` and `415` gains `UNSUPPORTED_MEDIA_TYPE` when it declares an `@Body` (JSON or multipart alike); `422` gains `INVALID_PARAMETER` when it binds a query, header or cookie member, and `INVALID_BODY` when it has a JSON DTO, union or `List` body that the check does not skip, a raw (untyped) `List` being skipped. Two distinct `409` exceptions of one route both appear, and so does the code of a `409` refusal (WEB-HANDLER-OUTCOME-14).

### WEB-HANDLER-ERRORSCHEMA-4 — The 500 response always documents INTERNAL_ERROR and never a status-derived fallback code
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-DISPATCHER-10, WEB-HANDLER-ERRORHEADERS-3, WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ERRORSCHEMA-9

`INTERNAL_ERROR` is in the code set of the 500 response of every operation: it is the uncaught path (`RequestDispatchHandler`) and the code of any 500 throwable without an explicit `@ErrorCode`. A declared throwable resolving to 500 that is not a `KekropWebException` gets no dedicated catch (WEB-HANDLER-DISPATCHER-10), so it contributes nothing: it reaches the wire only as `INTERNAL_ERROR`. What a `KekropWebException` resolving to 500 adds is in WEB-HANDLER-ERRORSCHEMA-9.

### WEB-HANDLER-ERRORSCHEMA-5 — Any other 5xx response documents INTERNAL_ERROR plus the explicit @ErrorCode values of its mapped throwables
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-ERRORSCHEMA-1

A throwable resolving there with no explicit `@ErrorCode` contributes nothing further, since its status-derived fallback is `INTERNAL_ERROR` too. `errors` is never documented (WEB-HANDLER-ERRORSCHEMA-1).

### WEB-HANDLER-ERRORSCHEMA-6 — Where no code is derivable the code stays a plain string without an enum
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-3

`errorCodeSchema` adds an `enum` only when the derived set is not empty. This is the honest answer for the nullable-return `404` (no throwable maps there and the dispatcher writes an empty body, no `ProblemDetails`), and also what a status such as the `413` of a body-binding route gets, since no code is derived for it.

### WEB-HANDLER-ERRORSCHEMA-7 — The documented failure statuses agree with the runtime: 422 for bound values, 404 for a non-String path value, 400 only for a body
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-2, WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-GENERICS-6, WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-7, WEB-HANDLER-FAILURECODES-9, WEB-HANDLER-VARIANTS-10, WEB-HANDLER-OUTCOME-14

`422` is declared for any route with a query, header or cookie member, `PageQuery` included, with the code enum `INVALID_PARAMETER`, and for a route with a JSON DTO, union or `List` body that the check does not skip (never a raw untyped `List`) with `INVALID_BODY`; a route with both lists both codes; `400` is declared only for a route with an `@Body`, and so is `408` with the code enum `REQUEST_TIMEOUT` (WEB-HANDLER-FAILURECODES-7); `404` for a route with a non-`String` path member. A returned refusal adds the response of its own status to these (WEB-HANDLER-OUTCOME-14). Inherited `PageQuery` members appear as parameters of the operation (WEB-HANDLER-GENERICS-6). An interceptor's own groups and body still add no code to the document (WEB-HANDLER-FAILURECODES-9), while the types its `before(...)` declares in `throws` do (WEB-HANDLER-FAILURECODES-6).

### WEB-HANDLER-ERRORSCHEMA-8 — The generator never claims a failure code its own failure-code set lacks
- **kind:** info
- **depends:** WEB-HANDLER-ERRORSCHEMA-3

The document derives `hasValueParam`, `hasConvertiblePathParam` and `hasBodyParam` from the same three facts `RouteTableBuilder.resolveFailureCodes` uses, so the two cannot drift.

### WEB-HANDLER-ERRORSCHEMA-9 — The 500 response documents INTERNAL_ERROR plus the explicit @ErrorCode of every declared KekropWebException resolving to 500 or to no status
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-4, WEB-HANDLER-ERRORHEADERS-3, WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-FAILURECODES-6

The documented `code` set of the 500 response is exactly what the generated dispatcher can emit for the operation: `INTERNAL_ERROR` (WEB-HANDLER-ERRORSCHEMA-4), plus the explicit `@ErrorCode` of every type in the method's `throws` clause, or in that of an interceptor's `before(...)` (WEB-HANDLER-FAILURECODES-6), that is a `KekropWebException` and resolves to status 500 or to no status, since the dispatcher treats both as an effective 500 with its own catch (WEB-HANDLER-ERRORHEADERS-3). The explicit code is the one `RouteTableBuilder.resolveErrorCode` finds by its closest-annotation walk, reused and never re-derived. A declared throwable that is not a `KekropWebException` adds nothing, even with `@StatusCode(500)` and `@ErrorCode`, and no status-derived fallback code is ever listed for 500 (the 5xx safety rule). The generator applies the same `KekropWebException` test as the dispatcher's skip condition, so the document and the catch cannot drift apart.

### WEB-HANDLER-ERRORSCHEMA-10 — The code enum of a non-5xx response also takes the codes of the types an interceptor's before(...) declares in throws
- **kind:** req
- **depends:** WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-FAILURECODES-6

For every type in the `throws` clause of the `before(...)` of an interceptor applied to the route whose resolved status matches the response, the `code` enum takes its `@ErrorCode` or the status-derived fallback, exactly as for a type in the route's own `throws` clause (WEB-HANDLER-ERRORSCHEMA-3). A type declared both by the route method and by an interceptor, or by two interceptors, appears once, and the enum of a route with no interceptor is unchanged.
