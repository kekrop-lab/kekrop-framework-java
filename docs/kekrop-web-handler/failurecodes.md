### WEB-HANDLER-FAILURECODES-1 — Every route can reach 500
- **kind:** req

`RouteTableBuilder.resolveFailureCodes` always includes `500` (an unhandled exception). A method declaring no `throws` clause reaches only the automatic codes plus `500`: the honest, build-time-knowable answer, since bodies are opaque and the framework does not guess which business exceptions one might throw.

### WEB-HANDLER-FAILURECODES-2 — A route binding a query, header or cookie member can reach 422
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-VALIDATION-1, WEB-HANDLER-FAILURECODES-4

`422` is added whenever the route binds at least one `QUERY`, `HEADER` or `COOKIE` member: a missing, unconvertible or out-of-range value (WEB-HANDLER-VALIDATION-1). `PageQuery` needs no condition of its own. A JSON body adds `422` on its own condition (WEB-HANDLER-FAILURECODES-4).

### WEB-HANDLER-FAILURECODES-3 — A route can reach 404 for an unconvertible path value or a nullable return
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1

`404` is added when the route binds a `PATH` member whose type is not `String` (a `String` path variable converts by definition), and when the effective return type, unwrapped from `Response<T>`, carries `@Nullable`.

### WEB-HANDLER-FAILURECODES-4 — A route declaring a @Body can reach 400, 415 and 413, and a JSON DTO or List body also 422
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-BODY-3, WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-4, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-VARIANTS-10

`400` is the one automatic 400 left (a malformed JSON body or malformed multipart framing), `415` is a content-type mismatch and `413` a body over the effective size cap. The `413` is unconditional on `@Body`, never split by multipart shape. `422` is added when the `@Body` is not multipart and its type is a DTO, a `@Variants` union or a `List` (WEB-HANDLER-BODYVALIDATION-1), for a missing required member or a member whose JSON value has the wrong type (WEB-HANDLER-BODYVALIDATION-4, WEB-HANDLER-BODYVALIDATION-12), so a body with any type-checked member adds it even when no member is required; a scalar, a raw (untyped) `List` or a multipart body adds none, and neither does a body whose DTO, or whose `List` element DTO, the check skips (WEB-HANDLER-BODYVALIDATION-9), since such a route can never answer `INVALID_BODY`.

### WEB-HANDLER-FAILURECODES-5 — Each declared throws type contributes the status its @StatusCode resolves to through its superclass chain
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-ANCESTRY-1, WEB-HANDLER-ERRORCODES-2, WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-FAILURECODES-11

The `throws` types are one source of the set; the refusals of a route returning `Outcome` are the other (WEB-HANDLER-FAILURECODES-11). The set includes, for every type in the route method's own declared `throws` clause (`KekropPlainMethod.getThrowableList()`, read structurally even for an unchecked type), the status found by walking the type's superclass chain to the closest `@StatusCode`, up to `java.lang.Object` or the first unresolvable ancestor. `resolveErrorCode` also runs for each such type, so a malformed `@ErrorCode` fails the build here (WEB-HANDLER-ERRORCODES-2). The types declared by the `before(...)` of the route's interceptors are walked the same way (WEB-HANDLER-FAILURECODES-6).

### WEB-HANDLER-FAILURECODES-7 — A route declaring a @Body, JSON or multipart, can reach 408, and a route without one cannot
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-ERRORSCHEMA-3, WEB-CORE-BODY-6, WEB-CORE-PROBLEM-6

`408` is added whenever the route declares an `@Body`, JSON or multipart alike, because reading the body below the minimum data rate answers `408` with code `REQUEST_TIMEOUT` (WEB-CORE-BODY-6, WEB-CORE-PROBLEM-6). The generated OpenAPI operation of such a route lists a `408` response with the `ProblemDetails` schema whose `code` enum includes `REQUEST_TIMEOUT`, next to its `400`, `413` and `415` responses. The operation of a route with no `@Body` lists no `408` response, since that route never reads a body.

### WEB-HANDLER-FAILURECODES-8 — The 408 of a body-taking route is documented whatever the minimum data rate setting is
- **kind:** info
- **depends:** WEB-HANDLER-FAILURECODES-7

The set of failure codes, and so the generated OpenAPI document, is a build-time artifact of the route's declaration and does not read the deployment's configuration. A route with an `@Body` therefore lists `408` even when a deployment switches the minimum data rate check off at runtime, where that status is then unreachable. The document states what the route can answer, not what one deployment does.

### WEB-HANDLER-FAILURECODES-6 — Each interceptor's declared before(...) throws contribute to the route's failure codes like the route method's own
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-INTERCEPTORS-6, WEB-HANDLER-INTERCEPTORS-7, WEB-HANDLER-INTERCEPTORS-10

Every type in the declared `throws` clause of the `before(...)` of each interceptor applied to the route (the set of WEB-HANDLER-INTERCEPTORS-6) contributes to the route's failure-code set, and so to its generated OpenAPI operation, by the rules of WEB-HANDLER-FAILURECODES-5: the status, the error code and the `@ResponseHeader` headers. A type declared by the route method and by an interceptor, or by two interceptors, counts once. Wherever an order matters, the types are taken in this order: the route method's own `throws` types first, in declaration order, then the types of each interceptor's `before(...)`, the interceptors in their run order (WEB-HANDLER-INTERCEPTORS-7), each in declaration order. A type an interceptor throws without declaring it adds nothing. A route with no interceptor is unchanged.

### WEB-HANDLER-FAILURECODES-9 — What an interceptor contributes beyond its declared throws stays out of the failure codes and the document
- **kind:** info
- **depends:** WEB-HANDLER-FAILURECODES-6

Not modelled: the codes reachable through an interceptor's own parameters (its groups' `422`, its body's `400`, `413`, `415` and `408`); `ParameterSource.INTERCEPTOR` stays excluded from the OpenAPI `parameters` array (not client-supplied input, like `CLIENT_IP`); the socket (AsyncAPI) side.

### WEB-HANDLER-FAILURECODES-10 — An @Idempotent route can reach 400, 409, 422 and 500 through the idempotency handling
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-7, WEB-HANDLER-IDEMPOTENT-10, WEB-HANDLER-IDEMPOTENT-16, WEB-HANDLER-FAILURECODES-11

The failure-code set of a route carrying `@Idempotent` adds `400` (a malformed key, and a missing one when `required = true`, WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-7), `409` (a key still in progress) and, only with `requestFingerprint = true` (WEB-HANDLER-IDEMPOTENT-16), `422` (a key reused with another request), and keeps the `500` every route has (WEB-HANDLER-FAILURECODES-1), which here can also be the refused cookie (WEB-HANDLER-IDEMPOTENT-10). The three statuses of the store are added as if its refusals were declared in the `throws` clause (WEB-HANDLER-FAILURECODES-5). A route without `@Idempotent` adds none of them. A `409` returned by the route as a refusal is a further source of the same status (WEB-HANDLER-FAILURECODES-11), so the status is listed once.

### WEB-HANDLER-FAILURECODES-11 — A route returning Outcome can reach the status of each of its refusals, and a refusal is never part of throws
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-4

The failure-code set of a route returning `Outcome` (WEB-HANDLER-OUTCOME-1) adds the status of every refusal type of its refusal set (WEB-HANDLER-OUTCOME-4), whether or not a thrown type maps to the same status; a status found twice counts once. The refusals come from the return type and not from the `throws` clause, so they add no type to the walk over declared throwables. The automatic and the `500` codes of the route are unchanged (WEB-HANDLER-FAILURECODES-1).
