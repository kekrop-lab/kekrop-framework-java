### WEB-HANDLER-OPENAPI-1 — The OpenAPI output is one fragment per controller and verb, a slice of the paths object at a collision-free resource path
- **kind:** req
- **depends:** WEB-DOC-11

`OpenApiFragmentGenerator.generate` registers, through one `Context.registerResource` call per fragment, the resource `META-INF/kekrop/openapi/<controller qualified name with slashes>.<verb lowercase>.json`. The content is `{"paths": {"<path>": {"<verb>": <Operation Object>}}}` plus an optional top-level `"tags": [{"name", "description"}]` when the controller carries a class-level `@Doc`, the unit that a plain map union (paths) and by-name dedup (tags) can merge. A controller's qualified name is unique and each handler owns a distinct verb, so two fragments cannot collide; no fragment is registered when no route resolves.

### WEB-HANDLER-OPENAPI-3 — Prose comes only from @Doc, @Example values are read verbatim, and an example value without one is made from the type
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-HANDLER-BINDING-11, WEB-HANDLER-OPENAPI-12

`@Doc` on the controller class becomes the tag description; on a route method, the operation `summary`; on the `@Body` parameter, the `requestBody` description; on a DTO field, the property's; on a group member, its parameter's `description` (none for an undocumented one). All else is derived structurally. A made example value (WEB-HANDLER-OPENAPI-12) fits the type the body check judges, not the application's own constraints (`@Min`, `@Size`, `@Pattern`, its code), which the build does not read; `@Example` on the member meets them. A file part is left out and the example stays. A union shows the variant with the smallest value. An example holds at most 1000 values: past that, optional parts are not shown, and a smallest value over it gives no example. So does a required JDK type without a made value, or a generic that grows through a collection the schema does not open; the build goes on.

### WEB-HANDLER-OPENAPI-4 — An @Example is checked at build time against the accepted scalar and enum set plus double and float
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-3, WEB-HANDLER-ENUMCODE-1

Like `@Query(def = ...)`, the value must parse as the field's type. The set is the one `RouteTableBuilder` recognizes for defaults plus `double` and `float`, because a general DTO field is not pinned to the narrower parameter-type set. For an enum field or record component the value is checked against the codes of the enum's constants (WEB-HANDLER-ENUMCODE-1), exactly and case-sensitively: the Java name of a constant whose code differs is refused, and the Java name of a constant without `@Code` is its code. An unparseable value, or one on a field whose type cannot honestly carry a single-string example (a nested object, a collection, an unresolvable type), fails with a `RouteTableException` and never yields a silently wrong specimen.

### WEB-HANDLER-OPENAPI-5 — A body type with an UploadedFile field renders multipart/form-data, any other body renders application/json
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-BODY-3

A body type the resolver cannot resolve defaults to JSON.

### WEB-HANDLER-OPENAPI-6 — Resolution is on demand through Context.neighbor and an unresolvable reference contributes nothing
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-HANDLER-ROUTETABLE-2

A group interface, a DTO's field type, an enum or a thrown exception's superclass chain is resolved lazily; an unresolvable reference contributes nothing further and is never guessed.

### WEB-HANDLER-OPENAPI-7 — The error responses describe the problem shape of kekrop-web-core, read structurally
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-HANDLER-CLASSPATH-2, WEB-HANDLER-ERRORSCHEMA-1, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-VARIANTS-10

The module may not depend on `kekrop-web-core`, so the shape of `ProblemDetails` is restated in the generator (its fields in `PROBLEM_DETAILS_FIELDS`), not read from a compile dependency. The shape and its code enum are WEB-HANDLER-ERRORSCHEMA-1 and the following facts. The operation of a route with a JSON DTO, `@Variants` union or `List` body lists a `422` response whose code set carries `INVALID_BODY` (WEB-HANDLER-FAILURECODES-4), alongside `INVALID_PARAMETER` when the route also binds a query, header or cookie member. A route whose body DTO the check skips, or whose body is a raw (untyped) `List` (WEB-HANDLER-BODYVALIDATION-9), lists no `INVALID_BODY`, and no `422` response at all when nothing else produces one.

### WEB-HANDLER-OPENAPI-8 — The fragments are written with a hand-rolled JSON serializer
- **kind:** info
- **depends:** WEB-HANDLER-CLASSPATH-3, WEB-HANDLER-CLASSPATH-2

`JsonWriter` serializes the fragment in this module, so no Jackson is on the build classpath of the codegen (WEB-HANDLER-CLASSPATH-2).

### WEB-HANDLER-OPENAPI-9 — A fragment generator writes only for a class that passed every build-time check of the dispatcher generator
- **kind:** info
- **depends:** WEB-HANDLER-HANDLERS-1, WEB-HANDLER-ROUTETABLE-2

The verb handler calls the dispatcher generator first and the OpenAPI generator second, so the document describes a controller whose dispatcher generation succeeded. The OpenAPI generator itself re-runs the parameter binding, body-less verb, path template, return and failure-code derivations it needs (WEB-HANDLER-ROUTETABLE-2).

### WEB-HANDLER-OPENAPI-10 — The description of every error response the OpenAPI generator lists equals the problem title the runtime writes for that status
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-7, WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-DISPATCHER-13, WEB-CORE-PROBLEM-18, WEB-HANDLER-CLASSPATH-2

For each error status `OpenApiFragmentGenerator` lists on an operation, the response `description` is exactly what `ProblemDetails.titleFor(status)` returns (WEB-CORE-PROBLEM-18): the standard reason phrase (422 is `Unprocessable Entity`), `Internal Server Error` for 500, and `Error` for a status with no standard phrase. The document therefore labels a response with the title the runtime puts in its body (WEB-HANDLER-DISPATCHER-13). The generator keeps its own status-to-phrase table and does not call `kekrop-web-core`, so WEB-HANDLER-CLASSPATH-2 stands. The description of a success response is not covered by this fact.

### WEB-HANDLER-OPENAPI-11 — An operation documents its operation id, tag, parameters, request body and success response from the route model
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-HANDLER-OPENAPI-12, WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-34

Each operation has `operationId` `<controller qualified name>#<method>(<VERB> <path>)`, the controller's simple name as its tag and the `@Doc` summary when present. A parameter has `in` (`path`, `query`, `header` or `cookie`; the body, the client address and an interceptor value are no parameters), `required` (always true for a path parameter, otherwise true unless the member is nullable) and a `schema`; the build-time default of a member becomes the `default` of its schema, a repeated query member is an array of that schema, and a `List<T>` header member is a `header` parameter whose schema is an array of the element schema with `style: simple`. `requestBody.required` is true unless the body parameter is nullable. The success response is keyed by the success code and, unless the route is `void` or returns `Outcome<Void, R>` (WEB-HANDLER-OPENAPI-34), holds `application/json` content with the schema and an `example`, except for a `DownloadFile` route (WEB-HANDLER-OPENAPI-24).

### WEB-HANDLER-OPENAPI-12 — A Java type becomes a JSON Schema fragment by a fixed mapping and an example is assembled from the @Example values of a DTO
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-4, WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12, WEB-HANDLER-ENUMCODE-3, WEB-HANDLER-VARIANTS-8, WEB-HANDLER-CONSTRUCTORS-2

`int`/`Integer` is `integer` `int32`, `long`/`Long` `integer` `int64`, `double`/`float` `number` of their format, `boolean` `boolean`, `String` `string`, `BigDecimal` `number`, `LocalDate` `string` `date`, `Instant` `string` `date-time`, an enum a `string` with its codes in `enum` (WEB-HANDLER-ENUMCODE-3), `UploadedFile` a `string` `binary`. A DTO is a `$ref` into `components.schemas` (WEB-HANDLER-SCHEMAS-1), whose schema has `type`, `properties` and, when a member qualifies, `required` (WEB-HANDLER-RECORDS-11), by Jackson names (WEB-HANDLER-RECORDS-12). A `@Variants` union `$ref`s a `oneOf` with a `discriminator` (WEB-HANDLER-VARIANTS-8). The `example` of a request body or response is assembled recursively from the DTO's `@Example` values (WEB-HANDLER-OPENAPI-4), and omitted when the type has none. It holds every required property but a file part, constructor parameters' too (WEB-HANDLER-CONSTRUCTORS-2), made from the type without an `@Example`; if no finite value fits, there is none.

### WEB-HANDLER-OPENAPI-13 — A @ResponseHeader on a route method becomes a header of the success response
- **kind:** req
- **depends:** WEB-DOC-16, WEB-HANDLER-OPENAPI-11, WEB-HANDLER-OPENAPI-15, WEB-HANDLER-OUTCOME-5

The headers declared on a route method become the `headers` object of the success response (the one keyed by the success code, WEB-HANDLER-OPENAPI-11), also for a `void`-body route, keyed by the declared name in declaration order. A route with no `@ResponseHeader` produces a fragment byte-identical to one produced without the feature. On a route returning `Outcome<T, R>` the headers are those of its success response only: a refusal answer carries no route header (WEB-HANDLER-OUTCOME-5), so a declared header is never listed on a refusal status.

### WEB-HANDLER-OPENAPI-14 — A @ResponseHeader on an exception class becomes a header of the error response of its status, united by name across the exceptions of one status
- **kind:** req
- **depends:** WEB-DOC-16, WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-OPENAPI-7, WEB-HANDLER-OPENAPI-15

For each type in a route's `throws` clause and in the `throws` clause of the `before(...)` of each of its interceptors (WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-FAILURECODES-6) the declarations are collected along its superclass chain, an ancestor's included; the same name on a subclass and an ancestor keeps the subclass's declaration. They become the `headers` of the error response of the status the type resolves to, in every operation listing it. Where several exceptions of one operation resolve to the same status their headers are united by name. A united header is `required: true` only when every one of those exceptions declares it and every such declaration has `required = true`; otherwise it is `required: false` (it is not declared by every exception, or any declaration has `required = false`). Failure codes reachable only through an interceptor's own parameters add no response and no header.

### WEB-HANDLER-OPENAPI-15 — A documented header is an OpenAPI Header Object with a description, required, a schema and an example
- **kind:** req
- **depends:** WEB-DOC-16, WEB-HANDLER-OPENAPI-4, WEB-HANDLER-OPENAPI-12

Each header is written as `"<name>": {"description"?, "required", "schema", "example"?}`. `description` is the `doc` text and is absent when it is empty; `required` is always written; `schema` comes from `type` by the fixed mapping of WEB-HANDLER-OPENAPI-12; `example` is the `example` text rendered as a value of `type` and is absent when it is empty.

### WEB-HANDLER-OPENAPI-16 — A @ResponseHeader on a place that cannot send a header fails the build
- **kind:** req
- **depends:** WEB-DOC-16, WEB-HANDLER-ERRORHEADERS-2, WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-5

The generator throws `RouteTableException` naming the class, the member and the offending value when `@ResponseHeader` stands on a route method whose return type is neither `Response<T>` nor `Outcome<T, R>` (it cannot set a header; an `Outcome` route sets the headers of its success response, WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-5), or on an exception class that is not a subtype of `KekropWebException` (its headers are never copied, WEB-HANDLER-ERRORHEADERS-2).

### WEB-HANDLER-OPENAPI-17 — An invalid or conflicting @ResponseHeader declaration fails the build
- **kind:** req
- **depends:** WEB-DOC-16, WEB-ERROR-8, WEB-HANDLER-OPENAPI-4, WEB-HANDLER-OPENAPI-12

The generator throws `RouteTableException` naming the class, the member and the offending value when: `name` is not an RFC 7230 token (the rule of WEB-ERROR-8) or equals `Content-Type` ignoring case (OpenAPI ignores that header); the same name, ignoring case, is declared twice on one method or one class; `type` is outside the scalar and enum set of WEB-HANDLER-OPENAPI-12 (a DTO, a collection, `UploadedFile`, an unresolvable type); a non-empty `example` does not parse as `type` by the parser of `@Example` (WEB-HANDLER-OPENAPI-4). Two exceptions declaring the same name with a different `type` for one status are refused too, naming both classes.

### WEB-HANDLER-OPENAPI-18 — A @ResponseHeader on a controller type or on a controller method that is not a route fails the build
- **kind:** req
- **depends:** WEB-DOC-16, WEB-HANDLER-OPENAPI-16

The generator throws `RouteTableException` naming the class and the member when `@ResponseHeader` or `@ResponseHeaders` stands on a controller type, or on a method of a controller that is not a route, because the generator never reads a header from either place and it would be silently undocumented. This extends the refusals of WEB-HANDLER-OPENAPI-16. An exception class that no route lists in `throws` is not refused: its headers are used by any route that lists it later.

### WEB-HANDLER-OPENAPI-19 — Where exceptions of one status declare the same header name, the first declaration in throws order supplies the documentation text
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-14, WEB-HANDLER-OPENAPI-17, WEB-HANDLER-FAILURECODES-6

When several exceptions of one operation resolve to the same status and declare the same header name with the same `type`, the generated Header Object takes `description` and `example` from the first of them in the order of WEB-HANDLER-FAILURECODES-6 (the route method's own `throws` types first, then those of each interceptor's `before(...)`); a differing `doc` or `example` on a later one is not reported and does not fail the build. Only a differing `type` is refused (WEB-HANDLER-OPENAPI-17). The `required` flag does not depend on the order (WEB-HANDLER-OPENAPI-14). Authors who want one wording keep the same `doc` on every exception that declares the header.

### WEB-HANDLER-OPENAPI-20 — An @Idempotent operation documents the Idempotency-Key header parameter with format uuid, required as the annotation says
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-11, WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-7

The operation of an `@Idempotent` route lists, beside its bound parameters (WEB-HANDLER-OPENAPI-11), one parameter `Idempotency-Key` with `in` `header`, a `schema` of `type` `string` and `format` `uuid`, and `required` equal to the `required` member of the annotation, so `true` when the annotation does not set it (WEB-HANDLER-IDEMPOTENT-7). The parameter is not a bound member: it is documented from the annotation, not from a group. A route without `@Idempotent` gets no such parameter.

### WEB-HANDLER-OPENAPI-21 — An @Idempotent operation documents the Idempotent-Replayed response header on its success response
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-13, WEB-HANDLER-OPENAPI-15, WEB-HANDLER-IDEMPOTENT-9

The success response of an `@Idempotent` operation (the one keyed by the success code, WEB-HANDLER-OPENAPI-13) has a header `Idempotent-Replayed` as an OpenAPI Header Object (WEB-HANDLER-OPENAPI-15) with `required: false`, a `schema` of `type` `string` with the single enum value `true`, and a description that it is present only on a replayed response (WEB-HANDLER-IDEMPOTENT-9). It is listed after the headers declared by `@ResponseHeader`. A route without `@Idempotent` has no such header.

### WEB-HANDLER-OPENAPI-22 — An @Idempotent operation lists the idempotency codes in its 400, 409, 422 and 500 responses, and with the request fingerprint off it has no IDEMPOTENCY_KEY_REUSED and no 422 of its own
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-10, WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-ERRORSCHEMA-4, WEB-HANDLER-OPENAPI-10, WEB-HANDLER-IDEMPOTENT-16

The code enum of each response is united with the codes the route has otherwise (WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-ERRORSCHEMA-4): the `400` response lists `INVALID_IDEMPOTENCY_KEY`, and `IDEMPOTENCY_KEY_REQUIRED` only when `required = true`; the `409` response `IDEMPOTENCY_KEY_IN_PROGRESS`; the `422` response `IDEMPOTENCY_KEY_REUSED`; the `500` response `IDEMPOTENCY_RESPONSE_SET_COOKIE` beside `INTERNAL_ERROR`. The four responses exist because of WEB-HANDLER-FAILURECODES-10 and carry the descriptions of WEB-HANDLER-OPENAPI-10. A route without `@Idempotent` lists none of these codes. With `requestFingerprint = false` (WEB-HANDLER-IDEMPOTENT-16) the operation does not list `IDEMPOTENCY_KEY_REUSED` and the idempotency handling adds no `422` response; a `422` the route has for another reason stays. The header parameter, the response header and the `400`, `409` and `500` codes are those of a route with the default.

### WEB-HANDLER-OPENAPI-23 — A @ConditionalGet operation lists a 304 response with no content and an ETag header, and any other operation lists no 304
- **kind:** req
- **depends:** WEB-DOC-9, WEB-HANDLER-OPENAPI-11, WEB-HANDLER-OPENAPI-15, WEB-RESPONSE-16

The operation of a `@ConditionalGet` route (WEB-RESPONSE-16) lists, beside its success and failure responses (WEB-HANDLER-OPENAPI-11), a `304` response that has no `content` and has an `ETag` header documented as an OpenAPI Header Object (WEB-HANDLER-OPENAPI-15), so the contract lists every code the route can answer (WEB-DOC-9). An operation of a route without `@ConditionalGet` lists no `304` response.

### WEB-HANDLER-OPENAPI-24 — The success response of a route that returns a DownloadFile is a binary body: no JSON content, no example and no DownloadFile schema
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-11, WEB-HANDLER-OPENAPI-25, WEB-HANDLER-MULTIPART-9, WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-11, WEB-BODY-7

A route returns a `DownloadFile` when the type of its success body, unwrapped as in WEB-HANDLER-MULTIPART-9, is `DownloadFile`: the bare type, `Response<DownloadFile>` or `Outcome<DownloadFile, R>` (the success body of an outcome, WEB-HANDLER-OUTCOME-3); the bare type and the `Response` may be `@Nullable`, an `Outcome` route may not (WEB-HANDLER-OUTCOME-11). No other form counts: a `DownloadFile` as the element of a collection or of `KekropPage`, as a member of a DTO or of a `@Variants` union is not a download. The response keyed by the success code has, for each media type of WEB-HANDLER-OPENAPI-25, one `content` entry whose only member is `schema` with `type: string` and `format: binary`. It has no `application/json` content and no `example`, and the fragment's `components.schemas` holds no `DownloadFile` schema. Its `description` and `headers`, and every other response of the operation, are those of any route.

### WEB-HANDLER-OPENAPI-25 — The content keys of a download response are the media types of @DownloadType in declared order, as written
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-24, WEB-DOC-19

On a route that returns a `DownloadFile` and carries `@DownloadType`, each entry of its `value` becomes one key of the success response's `content`, spelled as written and in the order of the array. The annotation adds nothing else to the document.

### WEB-HANDLER-OPENAPI-26 — A download route without @DownloadType has the single content key application/octet-stream
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-25

A route that returns a `DownloadFile` and carries no `@DownloadType` has exactly one key in the `content` of its success response: `application/octet-stream`.

### WEB-HANDLER-OPENAPI-27 — A @DownloadType on a method that is not a route fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-18

The generator throws `RouteTableException` naming the class, the method and the cause when `@DownloadType` stands on a method that carries no verb annotation, in a controller or in any other class the build sees, because the generator never reads a media type from it and it would be silently undocumented.

### WEB-HANDLER-OPENAPI-28 — A @DownloadType on a route that does not return a DownloadFile fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-24

The generator throws `RouteTableException` naming the class, the method and the cause when `@DownloadType` stands on a route whose success body is not a `DownloadFile` in the sense of WEB-HANDLER-OPENAPI-24, a `void` route included.

### WEB-HANDLER-OPENAPI-29 — A @DownloadType with an empty list fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-25, WEB-HANDLER-OPENAPI-26

The generator throws `RouteTableException` naming the class, the method and the cause when `@DownloadType({})` stands on a route, because a response with no media type cannot be described and the route would fall back silently to the default of WEB-HANDLER-OPENAPI-26.

### WEB-HANDLER-OPENAPI-30 — A blank entry of @DownloadType fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-25

The generator throws `RouteTableException` naming the class, the method and the offending entry when an entry of `@DownloadType` is empty or consists only of whitespace.

### WEB-HANDLER-OPENAPI-31 — An entry of @DownloadType that is not a well-formed type/subtype media type fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-25

An entry is well formed when it is exactly two non-empty names joined by one `/`, each name starting with a letter or digit and continuing with letters, digits and `!#$&-^_.+` (the restricted names of RFC 6838). The generator throws `RouteTableException` naming the class, the method and the offending entry for any other entry: one with a parameter (`text/plain; charset=UTF-8`), a wildcard (`image/*`), whitespace anywhere in it (also around it), no `/` or more than one.

### WEB-HANDLER-OPENAPI-32 — A duplicate entry of @DownloadType, compared without regard to case, fails the build
- **kind:** req
- **depends:** WEB-DOC-19, WEB-HANDLER-OPENAPI-25

The generator throws `RouteTableException` naming the class, the method and the duplicate entry when two entries of one `@DownloadType` are equal ignoring case (`image/png` and `Image/PNG`), because they would be one key of `content`.

### WEB-HANDLER-OPENAPI-33 — A route that does not return a DownloadFile gets the same fragment as before
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-11, WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-34

The fragment of a route whose success body is not a `DownloadFile` is byte for byte what the generator wrote before `@DownloadType` existed: a route returning a DTO, a `void` route, and an `Outcome` with another success body type than `Void` (WEB-HANDLER-OPENAPI-34) keep their `application/json` content, schema and example.

### WEB-HANDLER-OPENAPI-34 — The success response of an Outcome<Void, R> operation is a 204 with no content
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-20, WEB-HANDLER-OUTCOME-14, WEB-HANDLER-OPENAPI-11, WEB-HANDLER-OPENAPI-13

The operation of a route returning `Outcome<Void, R>` (WEB-HANDLER-OUTCOME-20) lists its success response under `204`, with no `content`, so with no schema and no example. The headers of the success response are listed on it as on any operation (WEB-HANDLER-OPENAPI-13). The refusals are listed as for any route returning `Outcome` (WEB-HANDLER-OUTCOME-14).
