### WEB-DOC-1 — @Doc carries prose on a class, method, parameter or DTO field and is retained at CLASS
- **kind:** req

`@Doc` targets `TYPE`, `METHOD`, `PARAMETER`, `FIELD` and `RECORD_COMPONENT`, has `RetentionPolicy.CLASS` and declares `String value()` with no default.

### WEB-DOC-2 — @Example carries one specimen value on a DTO field or record component and is retained at CLASS
- **kind:** req

`@Example` targets `FIELD` and `RECORD_COMPONENT` only (never a whole endpoint), has `RetentionPolicy.CLASS` and declares `String value()` with no default.

### WEB-DOC-3 — The documentation surface is exactly four annotations and carries only what cannot be derived
- **kind:** info
- **depends:** WEB-DOC-16, WEB-DOC-19

"Documentation annotations carry ONLY what cannot be derived - human prose, example values, and headers and file media types set imperatively. Everything structural is derived at build time." A route's path and verb come from the verb annotations and `@Route`; a parameter's source from its group or marker; its mandatory-ness from `@Nullable` and `@Query#def()`; a failure status from `@StatusCode`; a success status from `@Status`. `@ResponseHeader` is admitted as the third annotation because a response header is set imperatively at runtime (`Response.header(...)`, an exception's `header(...)`), so the build cannot derive it. `@DownloadType` is the fourth, for the same reason: a `DownloadFile` takes its media type at runtime, so the build cannot derive it. No other annotation names a status code, a type of a parameter or body, a parameter source or mandatory-ness: restating them is refused on principle, not merely left undone. This avoids Swagger-style annotation soup.

### WEB-DOC-16 — @ResponseHeader documents one response header on a route method or an exception class, is repeatable and has no runtime effect
- **kind:** req
- **depends:** WEB-DOC-1, WEB-RESPONSE-4, WEB-ERROR-8, WEB-HANDLER-OPENAPI-13, WEB-HANDLER-OPENAPI-14

`@ResponseHeader` targets `METHOD` and `TYPE`, is repeatable (container `ResponseHeaders`) and has `RetentionPolicy.CLASS`. Members: `String name()` with no default; `String doc()` default empty (prose); `Class<?> type()` default `String.class`; `boolean required()` default `true`; `String example()` default empty. On a route method it documents a header of the success response, on an exception class a header of the error response of that class's status. It only feeds the OpenAPI document: the generated dispatcher does not read it and what is sent on the wire is unchanged, so the header must still be set by the code (`Response.header(...)`, an exception's `header(...)`).

### WEB-DOC-4 — @Doc is prose with four placements and one meaning, and is the only source of documentation prose
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-3, FRAMEWORK-MATCHING-1

On a controller class it describes the class as a whole (for example an OpenAPI tag description), on a route handler method that operation, on a route handler parameter that parameter, on a DTO field (plain or record component) that field. The value is prose, never a status code, a type name or a parameter-source keyword. The system does not read Javadoc: codegen reads bytecode (FRAMEWORK-MATCHING-1) and Javadoc is not in the class file.

### WEB-DOC-5 — @Example is parsed at build time against the field's type and an unparseable value fails the build
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-4

Exactly like `@Query#def()`: `@Example("abc")` on an `int` field is a build error, so an example cannot rot silently when a field's type changes. The parser lives in `kekrop-web-handler`'s route-table builder (WEB-HANDLER-OPENAPI-4), a module this one does not depend on; the annotation only declares the contract.

### WEB-DOC-9 — API documentation follows standards: OpenAPI for HTTP and AsyncAPI for sockets, never a framework-owned format
- **kind:** info

The build already knows the whole contract: path, verb, parameter sources and types, return type, success code, every reachable failure code and its interceptors. Both documents are generated because a consumer application needs a front end and a front end without a contract is written twice.

### WEB-DOC-10 — Schemas are $ref based, emitted once per fragment into components.schemas and never inlined
- **kind:** info
- **depends:** WEB-HANDLER-SCHEMAS-1

Inlining would cut the cycle of a self-referencing DTO (a tree node) instead of expressing it. The generator side is WEB-HANDLER-SCHEMAS-1.

### WEB-DOC-11 — Documentation is written as one fragment per controller verb or per socket class, unconditionally at build time
- **kind:** info
- **depends:** ENGINE-RESOURCE-1

The engine invokes a handler once per class and ties one handler to one annotation; `kekrop-web` has seven independent verb triggers, so no single handler is invoked on every controller, and `Context#registerResource` takes finished bytes at the point one class is handled while a whole-application document is only complete after the last class. An OpenAPI operation or an AsyncAPI channel is self-contained, so a fragment needs nothing but the class in front of it. Every controller and socket class the build sees gets its fragment written into the jar (`META-INF/kekrop/openapi/...` and `META-INF/kekrop/asyncapi/...`), whatever the config flag `web.api-document-http-enabled` is set to. The system assembles no whole-run document at build time.

### WEB-DOC-13 — The fragments are merged and optionally served at runtime for both document kinds under one flag
- **kind:** info
- **depends:** WEB-CORE-DOCUMENT-1, WEB-CORE-DOCUMENT-11

`kekrop-web-core` scans the classpath once at startup for every OpenAPI fragment and every AsyncAPI fragment, merges each kind into its own document exactly once and serves each at its own fixed path, gated by one off-by-default flag (WEB-CORE-DOCUMENT-11). A merge failure in one document degrades only that document's path.

### WEB-DOC-15 — Each verb annotation has exactly one owner handler, which generates the dispatcher and then the documentation
- **kind:** info
- **depends:** ENGINE-CHAIN-4, WEB-HANDLER-HANDLERS-1

The engine admits one handler per annotation (ENGINE-CHAIN-4), so dispatch and OpenAPI generation for the seven verb annotations are not two handler families: one owner per verb calls the dispatcher generator, then the OpenAPI generator, mirroring the socket half's single owner. The seven-handler granularity suits build-time validation and error messages scoped to one verb (WEB-HANDLER-HANDLERS-1).

### WEB-DOC-18 — The member names of @ResponseHeader use its own vocabulary, doc for the prose and type for the value type
- **kind:** info
- **depends:** WEB-DOC-16, WEB-DOC-4

`@ResponseHeader` names its prose member `doc` (where `@Doc` calls it `value`) and its value type member `type`. The names are consistent within the annotation; the asymmetry with `@Doc` is accepted, not a defect to align.

### WEB-DOC-19 — @DownloadType names the media types of a route that returns a DownloadFile, sits on a method, is retained at CLASS and has no runtime effect
- **kind:** req
- **depends:** WEB-DOC-3, WEB-BODY-7, WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-25

`@DownloadType` (`org.kekrop.web.DownloadType`) targets `METHOD` only, has `RetentionPolicy.CLASS`, is not repeatable and declares `String[] value()` with no default. It names the media types in which the route answers, in the order in which the OpenAPI document lists them (WEB-HANDLER-OPENAPI-25). It only feeds the OpenAPI document (WEB-HANDLER-OPENAPI-24): the generated dispatcher does not read it, the `Content-Type` sent on the wire is always the one the returned `DownloadFile` names (WEB-BODY-7), and no run-time comparison of the two is made.
