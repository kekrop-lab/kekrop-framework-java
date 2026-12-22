### WEB-ERROR-1 — @StatusCode is a type-level annotation with one mandatory status code
- **kind:** req
- **depends:** WEB-REFUSAL-2

`@StatusCode` targets only `TYPE`, has `RetentionPolicy.CLASS` and declares exactly one member, `int value()`, with no default: the HTTP status a thrown exception class, or a returned refusal record (WEB-REFUSAL-2), maps to, on the failure path of a route handler method.

### WEB-ERROR-2 — @ErrorCode is a type-level annotation with one mandatory problem code
- **kind:** req
- **depends:** WEB-REFUSAL-2

`@ErrorCode` targets only `TYPE`, has `RetentionPolicy.CLASS` and declares exactly one member, `String value()`, with no default: the machine-readable problem code a thrown exception class, or a returned refusal record (WEB-REFUSAL-2), maps to. It is resolved exactly like `@StatusCode`: a build-time handler reads it, never the runtime.

### WEB-ERROR-3 — Neither @StatusCode nor @ErrorCode is @Inherited
- **kind:** req

Neither annotation type carries the `@Inherited` meta-annotation. A subclass of a ready-made or consumer exception that wants its own recognized status or code must redeclare the annotation on itself.

### WEB-ERROR-5 — An error code must be UPPER_SNAKE and is declared statically
- **kind:** info
- **depends:** WEB-ERROR-14, WEB-HANDLER-ERRORCODES-2, WEB-HANDLER-ERRORCODES-3

`@ErrorCode#value()` must match `[A-Z][A-Z0-9_]*`, the same convention `KekropViolation#code()` enforces at construction (WEB-ERROR-14). Declaring the code statically on the class, not deriving it from an instance, lets the generated OpenAPI list every code an operation can return. The build-time format check and the status-derived fallback for an exception with no `@ErrorCode` are WEB-HANDLER-ERRORCODES-2 and WEB-HANDLER-ERRORCODES-3.

### WEB-ERROR-6 — KekropWebException is the abstract unchecked base of the request-facing exceptions and carries no status or code of its own
- **kind:** req

`KekropWebException` is an abstract `RuntimeException` with protected constructors `(message)`, `(message, cause)` and `(message, errors)`, and carries neither `@StatusCode` nor `@ErrorCode`. `errors()` returns the `List<KekropViolation>`: empty and immutable by default, and the defensive immutable copy of the list given to the `(message, errors)` constructor.

### WEB-ERROR-7 — An exception carries response headers attached by a fluent header method that appends and returns itself
- **kind:** req

`header(name, value)` is final, records the header and returns the same exception; a second value under an already used name is appended to that name's value list (a name may repeat), mirroring `Response#header`. `headers()` is final and returns an immutable copy: an empty map when nothing was attached (an error response with no attached header carries no new header), otherwise name to immutable value list. Names are keyed exactly as given.

### WEB-ERROR-8 — A header is validated when attached: the name must be an RFC 7230 token and the value must carry no CR or LF
- **kind:** req

`header(name, value)` throws `IllegalArgumentException` when `name` is not one or more RFC 7230 `token` characters (letters, digits and `!#$%&'*+-.^_`|~`; so a separator, whitespace, empty name or CR/LF is refused) or when `value` contains a CR or LF character (header injection). A refused header is not recorded. Failing at attachment, never silently accepted and discovered at the wire, is the fail-fast rule.

### WEB-ERROR-9 — Headers are attached by an instance method, not a constructor parameter or a builder, so every existing subtype keeps its constructors
- **kind:** info

A consumer's own subclass attaches headers the same way, at the throw site or from inside its own constructor. The rule mirrors the append-not-replace behaviour of a `Response`'s headers.

### WEB-ERROR-10 — The generated dispatcher writes every attached header onto the error response, for every status including 500
- **kind:** info
- **depends:** WEB-ERROR-7

Alongside the `ProblemDetails` body, for an exception recognized as a genuine `KekropWebException` subtype (never a plain `@StatusCode` and `@ErrorCode` exception, which has no `headers()`), identically for a route handler method's thrown exception and for an interceptor's `before(...)` refusal, which run inside the same generated `try` block. A `KekropWebException` resolving to `500`, explicitly or by carrying no `@StatusCode`, still gets its headers written while the body stays the generic non-leaking `500` shape. The generation side is a `kekrop-web-handler` matter.

### WEB-ERROR-11 — Five ready-made exceptions map to 404, 400, 401, 403 and 409 with their own error codes
- **kind:** req

`KekropNotFoundException` (`@StatusCode(404)`, `@ErrorCode("NOT_FOUND")`), `KekropBadRequestException` (400, `BAD_REQUEST`), `KekropUnauthorizedException` (401, `UNAUTHORIZED`), `KekropForbiddenException` (403, `FORBIDDEN`) and `KekropConflictException` (409, `CONFLICT`) each extend `KekropWebException`, are non-final, offer constructors `(message)` and `(message, @Nullable cause)`, and report an empty `errors()` by default. A consumer's own exception carries the annotations the same way.

### WEB-ERROR-12 — KekropTooManyRequestsException is final, maps to 429 and sets Retry-After from a strictly positive seconds value
- **kind:** req
- **depends:** WEB-ERROR-7, WEB-DOC-16

`@StatusCode(429)`, `@ErrorCode("TOO_MANY_REQUESTS")`, constructors `(message, int retryAfter)` and `(message, cause, int retryAfter)`. Each sets the `Retry-After` header (RFC 9110 section 10.2.3) to `retryAfter` as a decimal number of seconds through the header mechanism (WEB-ERROR-7); `retryAfter <= 0` throws `IllegalArgumentException`. The class declares `@ResponseHeader(name = "Retry-After", type = int.class)` with a prose description (WEB-DOC-16), so every operation listing its `429` documents `Retry-After` as a required integer number of seconds with no consumer action.

### WEB-ERROR-13 — KekropTooManyRequestsException is final because calling the inherited header method from a non-final constructor trips javac's this-escape lint
- **kind:** info
- **depends:** WEB-ERROR-12

The lint (`-Xlint:all`) guards a risk that does not apply here, since `header(...)` is itself final and touches no subclass state, but sealing the leaf class is the smallest honest fix. It is the only one of the six ready-made exceptions that is final.

### WEB-ERROR-14 — A violation code is mandatory and must match UPPER_SNAKE
- **kind:** req

`KekropViolation` is a record `{code, field, in, allowed}`. The `code` is mandatory and must match `[A-Z][A-Z0-9_]*` (so a blank, lower-case or hyphenated code is refused with `IllegalArgumentException`). The rule is enforced at construction because a violation is built directly by application code, never resolved by a handler.

### WEB-ERROR-15 — A violation's field, source and allowed values are optional
- **kind:** req
- **depends:** WEB-CORE-JSON-1

`field`, `in` (a `ParameterSource`) and `allowed` may be `null`; `allowed` is stored as an immutable copy. In a response body an absent `field`, `in` or `allowed` is omitted (WEB-CORE-JSON-1).

### WEB-ERROR-17 — A problem body has no open map of extension members: code and errors for a thrown exception, the record components for a refusal
- **kind:** info
- **depends:** WEB-REFUSAL-2

The system does not accept arbitrary extension members (RFC 9457) on a problem body: an open map would let two independent producers collide on a member name with no framework arbitration. The extension-member set of a thrown exception's body is fixed by the framework (`code` and `errors` only). The extra members of a returned refusal's body (WEB-REFUSAL-2) are the closed set of its record's components, known at build time, never an open map.

### WEB-ERROR-18 — A subclass supplies a fixed violation list through a constructor or overrides errors(), and no message-cause-errors constructor exists
- **kind:** info
- **depends:** WEB-ERROR-6

A subclass passes a fixed list to the `(message, errors)` constructor, or overrides `errors()` for a lazily computed or cause-carrying case. There is no `(message, cause, errors)` constructor.

### WEB-ERROR-19 — ParameterSource is QUERY, HEADER and COOKIE with a lower-case wire name and a lookup by that name
- **kind:** req

`ParameterSource` is an enum of `QUERY`, `HEADER`, `COOKIE`. `wireName()` is the lower-case constant name (`query`, `header`, `cookie`), the OpenAPI `in` spelling; `fromWireName(String)` returns the constant whose wire name equals the argument exactly, or `null`.

### WEB-ERROR-20 — The violation source is a typed enum; a path source and the body are not modelled
- **kind:** info

A path source is deliberately not modelled: an unconvertible path value answers `404` with no hint, and the `@Body` is no source either. The source is never a bare string.

### WEB-ERROR-23 — An exception with no @StatusCode anywhere in its hierarchy answers 500, logged in full, with nothing leaking into the response
- **kind:** info
- **depends:** WEB-ERROR-1, WEB-CORE-DISPATCH-4, WEB-HANDLER-DISPATCHER-10

The annotation itself does nothing at runtime; this fallback is the runtime's generic `500` for anything the generated dispatcher did not recognize (WEB-CORE-DISPATCH-4), and the handler's treatment of a declared exception that resolves to `500` is WEB-HANDLER-DISPATCHER-10.

### WEB-ERROR-24 — The retryAfter argument of KekropTooManyRequestsException has no upper bound
- **kind:** info
- **depends:** WEB-ERROR-12

No maximum is applied to `retryAfter`, and a very large value is the caller's choice.
