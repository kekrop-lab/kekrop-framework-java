### WEB-HANDLER-DISPATCHER-1 — Each controller and verb gets one registrar and each route method one dispatcher, both implementing the runtime interface directly
- **kind:** req

For every distinct route method of a controller under a verb, `DispatcherGenerator` creates one dispatcher class implementing `org.kekrop.web.core.server.KekropWebHandler` directly; it creates one registrar per controller and verb implementing `org.kekrop.web.core.server.KekropWebRouteRegistrar` directly, registering one dispatcher instance per method and never one dispatcher branching on the path. Neither goes through an intermediate type, because the plugin's scan reads only a class's own declared interfaces and an inherited one is invisible, so discovery would fail silently with no error and no routes. Names derive from the controller's qualified name plus the verb (registrar) or the verb and method name (dispatcher), collision-free by construction as in the per-entity registrar precedent.

### WEB-HANDLER-DISPATCHER-2 — The generated handle calls the controller's static method directly, with no reflection and no instantiation
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-1, WEB-HANDLER-ROUTETABLE-5

`handle` builds every group argument, calls the static route method, applies the response rules and maps a recognized exception to its status. The system uses no reflection and no runtime classpath scanning, and a controller is never instantiated (WEB-HANDLER-ROUTETABLE-5).

### WEB-HANDLER-DISPATCHER-3 — Two methods sharing a name under the same verb are a build error
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-1

The dispatcher name derives from the method name, so a second overload would silently replace the first in the generator's accumulation map, the "silent and undiscoverable" failure of two handlers colliding on one dispatcher class moved to generation time. The generator fails the build instead. The framework never overloads a route method by parameter shape: `RouteEntry` states that the parameter list is bound by annotation, so a descriptor-based key could not have been the right fix.

### WEB-HANDLER-DISPATCHER-4 — The instance-field warning fires once per controller, not once per verb
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-7

The warning is a pure function of the controller's declared routes: it is emitted by the dispatch of the first verb, in `HttpVerb`'s declaration order, for which the controller declares any route. A controller with five verbs and one instance field is warned about it once.

### WEB-HANDLER-DISPATCHER-5 — The once-per-controller rule is a pure function because handlers share no mutable state
- **kind:** info
- **depends:** WEB-HANDLER-DISPATCHER-4

A flag shared between the per-verb handler dispatches would be mutable static state shared between handlers, which the module's rule for handlers forbids; the first-declared-verb computation needs none.

### WEB-HANDLER-DISPATCHER-6 — A returned Response is unwrapped in full, with headers, cookies and body, before the nullable check
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-2, WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-5

The `Response` carried by the success outcome of a route returning `Outcome` is unwrapped by this rule too (WEB-HANDLER-OUTCOME-3), while a refusal outcome has no headers or cookies to write (WEB-HANDLER-OUTCOME-5). Headers (a name may repeat, so the copy is never collapsed into a one-value-per-name map), cookies and the body of a returned `Response<T>` are written to the response, and headers and cookies are attached before the nullable-body 404 check, so a `Response<Void>`-shaped 404 still carries whatever the controller attached. The not-modified outcome of a `@ConditionalGet` route (WEB-HANDLER-DISPATCHER-15) takes the same header and cookie path: its headers are written exactly as the `Response` carries them, with no `ETag`-specific normalisation, so no de-duplication and no case folding of a second `ETag` value or key that the route added through `header(...)`.

### WEB-HANDLER-DISPATCHER-8 — A void route answers 204, otherwise the @Status value or 200, and a null @Nullable result answers 404
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-NULLABILITY-1, WEB-HANDLER-OUTCOME-4, WEB-HANDLER-OUTCOME-20

`RouteTableBuilder.resolveSuccessCode` returns `204` for a `void` method and for a route returning `Outcome<Void, R>` (WEB-HANDLER-OUTCOME-20), and otherwise the value of `@Status`, else `200`; `204` takes precedence over `@Status`. A `@Nullable` return, bare or the body of a `Response<T>`, that is actually `null` at runtime answers `404` with an empty body and no problem object. These rules govern the success answer of a route only: the refusal outcome of a route returning `Outcome` answers the status of its record and takes neither `@Status` nor the `404` rule (WEB-HANDLER-OUTCOME-4), and a not-modified outcome of a `@ConditionalGet` route answers `304` (WEB-HANDLER-DISPATCHER-15), takes neither the `@Status` value nor the `404` rule, and is never read as a `null` body.

### WEB-HANDLER-DISPATCHER-9 — A thrown exception recognized through @StatusCode is mapped to that status with the walk the build-time failure codes use
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-2, WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-ERRORCODES-1, WEB-HANDLER-OUTCOME-4

The catch clause for each type in the route method's `throws` clause maps it to the status `RouteTableBuilder.resolveStatusCode` resolves through the superclass chain, the same walk as the build-time failure-code set, reused and not re-derived. The response body is the machine-readable problem of WEB-HANDLER-ERRORCODES-1. A thrown exception is not the only non-2xx answer of a route: a returned refusal is the other, answered by its own dispatch and with its own body (WEB-HANDLER-OUTCOME-4), never through a catch clause.

### WEB-HANDLER-DISPATCHER-10 — A declared exception that is not a KekropWebException and resolves to 500 gets no catch clause
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-9, WEB-HANDLER-ERRORHEADERS-3, WEB-ERROR-10

Such an exception, with status 500 or no resolvable status, is left to `RequestDispatchHandler`, which already maps anything escaping `handle` to a generic, non-leaking 500. It carries no `headers()` worth copying, and re-catching it would only risk narrowing that behavior. A genuine `KekropWebException` resolving to 500 does get a catch clause (WEB-HANDLER-ERRORHEADERS-3).

### WEB-HANDLER-DISPATCHER-11 — The automatic KekropBadRequestException catch is emitted whenever the route or one of its interceptors binds a parameter or a body
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-9, WEB-HANDLER-INTERCEPTORS-10, WEB-HANDLER-VALIDATION-9

`KekropBadRequestException`, the base every remaining automatic 400 is thrown as (a malformed JSON body, malformed multipart framing, or one a route or interceptor throws itself), is caught regardless of the method's `throws` clause, unless the declared throwables already name that exact type. A bound query, header or cookie value is a 422 and a path value a 404, so this catch is the backstop of WEB-HANDLER-VALIDATION-9 for them and not their live path.

### WEB-HANDLER-DISPATCHER-12 — @Loggable still works on a static controller method
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-2, ENGINE-RELOCATION-1

`Context.relocateBodyToHelper` creates the helper with the same signature and modifiers, and `static` is not among its documented exclusions (constructors and static initializers, non-plain class kinds, a parameter or return type that is itself a type variable or an array of one; ENGINE-RELOCATION-1), so the body of a static controller method woven by `LoggableHandler` is relocated and still invoked by the generated dispatcher.

### WEB-HANDLER-DISPATCHER-13 — Every problem title the generated dispatchers write is the status's standard reason phrase (500 is Internal Server Error), resolved at runtime through kekrop-web-core
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-9, WEB-CORE-PROBLEM-18, WEB-HANDLER-CLASSPATH-2

The `ProblemDetails` of every mapped-status catch clause, in both the HTTP dispatcher and the socket half, takes its title from the `kekrop-web-core` lookup (WEB-CORE-PROBLEM-18) at runtime. The generators hold no title table of their own and bake no title constant: the handler's main sources never depend on `kekrop-web-core` (WEB-HANDLER-CLASSPATH-2), and generated bytecode calls only the framework's own runtime classes.

### WEB-HANDLER-DISPATCHER-14 — A JSON @Body request without an application/json Content-Type is answered 415 before the body is read
- **kind:** req
- **depends:** WEB-BODY-3, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-ERRORCODES-6

For a non-multipart `@Body` the generated dispatcher requires the request's `Content-Type` to start with `application/json`, compared case-insensitively, so `application/json; charset=UTF-8` passes. A missing `Content-Type`, or any other media type, answers `415` with code `UNSUPPORTED_MEDIA_TYPE` and the fixed detail "The request body's Content-Type must be application/json."; the body is not read and the route method does not run.

### WEB-HANDLER-DISPATCHER-15 — A @ConditionalGet route answers 304 with the response's headers and cookies and no body when it returns the not-modified outcome
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-DISPATCHER-8, WEB-RESPONSE-16, WEB-RESPONSE-17

When the `Response` returned by a `@ConditionalGet` route is the not-modified outcome (WEB-RESPONSE-17), the generated dispatcher answers `304`, writes the headers of the `Response`, its `ETag` among them, and its cookies, and writes no body and no `Content-Type`. Any other `Response` of the route, and any other return of it, gets the normal answer unchanged (WEB-HANDLER-DISPATCHER-6, WEB-HANDLER-DISPATCHER-8), the `@Status` value included. The `@Nullable` and `404` rule applies to the normal answer only. The same holds for a `@Get` route and for a `@Head` route.

### WEB-HANDLER-DISPATCHER-16 — A not-modified outcome returned by a route without @ConditionalGet is a defect of the route and answers 500, never 304
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-ERRORSCHEMA-4, WEB-RESPONSE-17

When a route that returns `Response<T>` and carries no `@ConditionalGet` returns the not-modified outcome (WEB-RESPONSE-17), the generated dispatcher answers `500` through the internal-failure path that answers any uncaught failure (WEB-HANDLER-ERRORSCHEMA-4), and never `304` (WEB-HANDLER-DISPATCHER-15). The outcome is not a body and is not read as a `null` one.
