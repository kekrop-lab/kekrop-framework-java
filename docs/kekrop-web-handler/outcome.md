### WEB-HANDLER-OUTCOME-1 — An HTTP route may return Outcome, and its refusal set is the record R or the records reachable through the permits of the sealed R
- **kind:** req
- **depends:** WEB-OUTCOME-1, WEB-REFUSAL-1, WEB-REFUSAL-2

An HTTP route method may declare the return type `Outcome<T, R>` (WEB-OUTCOME-1). The refusal set of the route is `R` itself when `R` is a record implementing `KekropRefusal` (WEB-REFUSAL-1), and otherwise every record reachable through the `permits` of `R` when `R` is a sealed interface extending `KekropRefusal`; a permitted sealed sub-interface is walked in turn (WEB-REFUSAL-2). The records of the set are the refusal types of the route that the following facts name. A route that returns a `Response<T>`, a plain body or nothing is unchanged.

### WEB-HANDLER-OUTCOME-2 — An R that is neither a refusal record nor a sealed refusal interface, or a permitted subtype that is neither a record nor a sealed interface, fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-1

A route whose `Outcome<T, R>` has an `R` that is neither a record implementing `KekropRefusal` nor a sealed interface extending it fails the build. So does a sealed `R` with a permitted subtype that is neither a record nor a sealed interface. The error names the route and the type at fault.

### WEB-HANDLER-OUTCOME-3 — A success outcome is answered exactly as a route returning that Response is answered
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-1, WEB-OUTCOME-2, WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-DISPATCHER-8, WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-DISPATCHER-16, WEB-HANDLER-OUTCOME-20

When the returned `Outcome` is not refused (WEB-OUTCOME-2), the answer is the one a route returning the carried `Response<T>` gets: `@Status` or the implicit status, the headers and cookies of the `Response`, the body, the `404` of a `null` `@Nullable` body, and the not-modified outcome under `@ConditionalGet` (WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-DISPATCHER-8, WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-DISPATCHER-16). The one exception is a route returning `Outcome<Void, R>` (WEB-HANDLER-OUTCOME-20); any other route returning `Outcome` gets no success rule of its own.

### WEB-HANDLER-OUTCOME-4 — A refusal outcome is answered through writeRefusal with the status and code resolved at build time for its record type, chosen by a generated type test
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-1, WEB-OUTCOME-2, WEB-OUTCOME-3, WEB-CORE-REFUSAL-5, WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-ERRORCODES-1

For each refusal type of the route (WEB-HANDLER-OUTCOME-1) the generator resolves at build time the status, by the closest-`@StatusCode` walk used for thrown types (WEB-HANDLER-FAILURECODES-5), and the explicit `@ErrorCode` (WEB-HANDLER-ERRORCODES-1). The generated dispatcher selects the record by a type test on the carried refusal and calls `KekropWebResponse.writeRefusal` with the refusal, that status and that code (WEB-CORE-REFUSAL-5). The type test is a `Class.isInstance` call on a class literal: no member is looked up and no annotation is read through reflection at run time. `@Status` of the route never applies to a refusal (WEB-OUTCOME-3).

### WEB-HANDLER-OUTCOME-5 — A refusal answer carries no header and no cookie of the route
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-IDEMPOTENT-9

The answer to a refusal has the status, the problem content type and the body of `writeRefusal` (WEB-HANDLER-OUTCOME-4) and nothing a route attaches to a success answer: no header and no cookie of a `Response` (WEB-HANDLER-DISPATCHER-6) is written for it. On an `@Idempotent` route a replayed refusal still carries the `Idempotent-Replayed` header like any replay (WEB-HANDLER-IDEMPOTENT-9).

### WEB-HANDLER-OUTCOME-6 — A refusal record without @StatusCode, or with a status outside 400 to 499, fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-HANDLER-FAILURECODES-5, WEB-CORE-REFUSAL-2

The status of a refusal record is resolved by the closest-annotation walk of thrown types (WEB-HANDLER-FAILURECODES-5), reused and not re-derived. A refusal record for which the walk finds no `@StatusCode`, or finds a status below `400` or above `499`, fails the build, so the refusal of WEB-CORE-REFUSAL-2 cannot happen at run time. The error names the route, the refusal type and the rule.

### WEB-HANDLER-OUTCOME-7 — A refusal record without an explicit @ErrorCode, or with a code that is not UPPER_SNAKE, fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-HANDLER-ERRORCODES-2, WEB-HANDLER-ERRORCODES-3, WEB-ERROR-5

A refusal record has no status-derived fallback code (WEB-HANDLER-ERRORCODES-3): one without an explicit `@ErrorCode` found by the closest-annotation walk fails the build. An explicit value that is not UPPER_SNAKE (WEB-ERROR-5, WEB-HANDLER-ERRORCODES-2) fails it too. The error names the route, the refusal type and the rule.

### WEB-HANDLER-OUTCOME-8 — A refusal record component named status, title, detail, code or errors fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-REFUSAL-2, WEB-CORE-REFUSAL-4

Those five names are members of the problem body that the refusal record's components follow (WEB-CORE-REFUSAL-4), so a refusal record with a component of one of those names fails the build (WEB-REFUSAL-2). The error names the route, the refusal type and the rule.

### WEB-HANDLER-OUTCOME-9 — An error code both returned as a refusal and in the failure-code set of the same route fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-7, WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-ERRORSCHEMA-10, WEB-HANDLER-FAILURECODES-10

When the code of a refusal record of a route is also a code of the route's failure-code set, the build fails: the thrown types' codes, of the method and of its interceptors, the framework's own mechanically emitted codes of WEB-HANDLER-ERRORSCHEMA-3 and WEB-HANDLER-ERRORSCHEMA-10, and, on an `@Idempotent` route, the codes its idempotency handling can emit (WEB-HANDLER-FAILURECODES-10, for example `IDEMPOTENCY_KEY_IN_PROGRESS`), whatever the status. A code therefore names one body shape and one storage behaviour. The error names the route, the refusal type and the rule.

### WEB-HANDLER-OUTCOME-10 — Two refusal records of one route with the same error code fail the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-7

Two records of the refusal set of one route that resolve to the same error code fail the build, whether or not their statuses agree. The error names the route, the refusal types and the rule.

### WEB-HANDLER-OUTCOME-11 — An Outcome return marked @Nullable fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-1, WEB-RESPONSE-2

A refusal is the way a route says that something is not there, so a route method returning `Outcome` with `@Nullable` fails the build, naming the route and the rule. A `null` `Outcome` of an unmarked route stays refused as every `null` return is (WEB-RESPONSE-2).

### WEB-HANDLER-OUTCOME-12 — Every build error of the Outcome checks names the route, the type at fault and the rule
- **kind:** info
- **depends:** WEB-HANDLER-OUTCOME-2, WEB-HANDLER-OUTCOME-6, WEB-HANDLER-OUTCOME-7, WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-9, WEB-HANDLER-OUTCOME-10, WEB-HANDLER-OUTCOME-11, WEB-HANDLER-OUTCOME-18

The checks of these facts fail the build before any dispatcher or document is written, and each message carries the route, the offending type (the refusal type, or `R`) and the rule broken, so that the fix is clear from the message alone. The `@Nullable` check names no type but the route.

### WEB-HANDLER-OUTCOME-13 — On an @Idempotent route a returned refusal is stored with the key record and replayed unchanged without running the route
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-HANDLER-IDEMPOTENT-9, WEB-IDEMPOTENCY-EXECUTE-2, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-EXECUTE-5

The refusal answer of an `@Idempotent` route is the response of the route invocation that the store records (WEB-HANDLER-IDEMPOTENT-9): the route's effect and the key record commit together and the status, the body and the kept headers are stored (WEB-IDEMPOTENCY-EXECUTE-2). A repeat with the same key answers the same status and the same body bytes and does not run the route (WEB-IDEMPOTENCY-EXECUTE-3). A refusal throws nothing, so it never rolls back (WEB-IDEMPOTENCY-EXECUTE-5). The idempotency module needs no change for it.

### WEB-HANDLER-OUTCOME-14 — The operation of an Outcome route lists the status of each refusal, with its code united with the thrown codes of that status
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-OPENAPI-10

The OpenAPI operation lists a response for the status of every refusal type of the route, described by the problem title of the status (WEB-HANDLER-OPENAPI-10). The documented `code` set of that response contains the code of each refusal with that status, beside the codes thrown types and the framework have for the same status (WEB-HANDLER-ERRORSCHEMA-3); a refusal status that nothing else maps to is listed all the same.

### WEB-HANDLER-OUTCOME-15 — A refusal's body schema is its own and is emitted once into components.schemas and referenced
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-14, WEB-HANDLER-OPENAPI-12, WEB-HANDLER-SCHEMAS-1, WEB-DOC-10, WEB-CORE-REFUSAL-1

The schema of a refusal body has the properties `status`, `title`, `detail` and `code`, then one property per record component, in declaration order, each with the type schema the generator produces for a DTO member (WEB-HANDLER-OPENAPI-12); it has no `errors` property (WEB-CORE-REFUSAL-1). It is emitted once into `components.schemas`, with the schemas its components refer to, and every use of it is a `$ref` (WEB-HANDLER-SCHEMAS-1, WEB-DOC-10).

### WEB-HANDLER-OUTCOME-16 — Where a status has more than one body shape its response body is a oneOf of the shapes
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-15, WEB-HANDLER-SCHEMAS-5

When the response of a status can carry more than one body shape, a refusal and the problem of a thrown type, or two refusals, its body schema is a `oneOf` with one entry per shape: the `$ref` of each refusal schema and the problem schema of a thrown type, which stays inline (WEB-HANDLER-SCHEMAS-5). A status with one shape names it directly, with no `oneOf`.

### WEB-HANDLER-OUTCOME-17 — The generated refusal type test is Class.isInstance on a class literal because the bytecode writer does not lower InstanceOfExpression
- **kind:** info
- **depends:** WEB-HANDLER-OUTCOME-4

`kekrop-model` has an `InstanceOfExpression`, but the expression lowering of `kekrop-bytecode` has no case for it and rejects an unsupported expression kind with `UnsupportedOperationException`, so the generated dispatcher cannot use it. It tests the type of a carried refusal with `Class.isInstance` on a class literal instead, which looks up no member and reads no annotation through reflection at run time (WEB-HANDLER-OUTCOME-4). This is a consequence of the writer's current scope, not a design preference.

### WEB-HANDLER-OUTCOME-18 — A refusal record that writes itself, by @JsonValue or a class-level @JsonSerialize, fails the build
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-4, WEB-CORE-REFUSAL-1, WEB-HANDLER-BODYTYPES-7

A refusal body is a closed set of members, one per record component (WEB-CORE-REFUSAL-1), so a refusal record with a `@JsonValue` or a class-level `@JsonSerialize`, its own or inherited from an interface, fails the build. The error names the route, the refusal type, the annotation and the reason. A class-level `@JsonSerialize` counts only when it names `using` or `converter`, not with other settings only, such as `typing`; on a single component it is allowed. A `@JsonValue` on a method counts only when the method is non-static and has no parameters; when it is switched off is as in WEB-HANDLER-BODYTYPES-7. An annotation inside a `@JacksonAnnotationsInside` bundle on the record, a component or a method counts like the annotation itself. These limits do not narrow the exemption of WEB-HANDLER-BODYTYPES-7 for other classes.

### WEB-HANDLER-OUTCOME-19 — The check of a self-writing refusal record does not see a @JsonValue on an interface default method
- **kind:** info
- **depends:** WEB-HANDLER-OUTCOME-18, BYTECODE-OPACITY-4

A refusal record that inherits `@JsonValue` from an interface `default` method builds, because that method is not modelled (BYTECODE-OPACITY-4).

### WEB-HANDLER-OUTCOME-20 — A success of an Outcome<Void, R> route is answered 204 with no body and no Content-Type
- **kind:** req
- **depends:** WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-11, WEB-HANDLER-DISPATCHER-8, WEB-HANDLER-DISPATCHER-16, WEB-HANDLER-IDEMPOTENT-9, WEB-OUTCOME-5

A route returning `Outcome<Void, R>` builds without `@Nullable` (with it, WEB-HANDLER-OUTCOME-11). A success answers `204` with no body and no `Content-Type`, plus the headers and cookies of the carried `Response`. As on a `void` route (WEB-HANDLER-DISPATCHER-8), `204` takes precedence over `@Status`, and the `404` rule of a `null` body does not apply. A not-modified outcome stays the defect of WEB-HANDLER-DISPATCHER-16. On an `@Idempotent` route the `204` is stored and replayed with no body (WEB-HANDLER-IDEMPOTENT-9).
