### WEB-HANDLER-MULTIPART-1 — A multipart @Body and a DownloadFile return are bound
- **kind:** info
- **depends:** WEB-CORE-MULTIPART-1, WEB-CORE-REQUEST-7

The build raises no error for a multipart `@Body` or a `DownloadFile` return: both shapes are bound by the generated dispatcher, the multipart body through `MultipartParser` and the download through `writeDownload` (WEB-CORE-MULTIPART-1, WEB-CORE-REQUEST-7).

### WEB-HANDLER-MULTIPART-2 — A multipart body binds through MultipartParser; the generator answers 415 and 400 itself and lets the 413 propagate to the core
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-1, WEB-HANDLER-ERRORCODES-6, WEB-CORE-METRICS-5

The 415 content-type mismatch, the 413 size breach and the 400 malformed-framing paths stay inside `kekrop-web-core`. The generator maps `KekropUnsupportedMediaTypeException` (415) through its `@StatusCode`, with the declared-throwable catch mechanism. It does not handle `KekropPayloadTooLargeException` at all: the exception propagates out of the generated `handle`, and wherever a generated catch clause could match a supertype of it, a catch ahead of that clause rethrows it unchanged. The core's dedicated catch then answers 413, logs it and counts it (WEB-CORE-METRICS-5), whether or not the route declares `throws KekropWebException`. `KekropMultipartParseException` needs no catch of its own for the status: it extends `KekropBadRequestException` (and has the dedicated catch of WEB-HANDLER-ERRORCODES-6).

### WEB-HANDLER-MULTIPART-3 — The body DTO is constructed directly: a no-argument constructor, mutable fields, and the part name is the field name
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-2, WEB-HANDLER-RECORDS-7

The generator emits `new <BodyType>()` and one direct field assignment per declared instance field, with no reflection. A body type with no no-argument constructor, or with a `final` field, fails the build naming the field and the reason, instead of failing at class-load time with a less specific message. There is no `@Part` annotation: a part is matched by name against the field name, as a JSON body treats the type as the contract. A record body is the exception (WEB-HANDLER-RECORDS-7).

### WEB-HANDLER-MULTIPART-4 — Only UploadedFile and String fields of a multipart DTO are bound and any other field type fails the build
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-3

`UploadedFile` is read through `MultipartFormData.file` and `String` through `MultipartFormData.field`. A repeated field or file (`List<UploadedFile>`, `List<String>`), a nested DTO or any other scalar type fails the build naming the field and its type: these shapes are not specified, so failing fast is the honest answer and not a guess at a contract nobody specified.

### WEB-HANDLER-MULTIPART-5 — The multipart parse uses the live configuration read from the request
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-2

The `KekropWebConfig` handed to `MultipartParser.parse` is `request.config()`, the configuration the accepting server was started with, not a fixed instance built from the `DEFAULT_*` constants. An operator's override of a hard upload limit is honoured on this path: a part over the configured per-file limit answers 413 and one within a raised limit is accepted. The system has no static configuration accessor, because two independent `KekropWeb` runtimes may share one JVM.

### WEB-HANDLER-MULTIPART-7 — A multipart field is required unless it is declared @Nullable, and a missing required part answers 400 naming it
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-3

A field with no nullability annotation is treated exactly like an explicit `@NotNull` one: required; only `@Nullable` opts out and binds `null` when the part is absent. A required part the request does not supply answers 400 naming the part, the same status as the other automatic 400s, never a silent `null` through a declared not-null contract and never a build error, because only the request can say whether a part was sent. The check is per request. The default is written down because a consumer's DTO is under no obligation to follow this project's annotation convention.

### WEB-HANDLER-MULTIPART-8 — An extra multipart part with no matching field is ignored
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-3

Forms grow and clients lag, so a part for which the DTO declares no field must not fail the request. The binding loop walks the DTO's declared fields and never the parts the request sent.

### WEB-HANDLER-MULTIPART-9 — A DownloadFile return reuses the Response unwrap and nullable machinery and differs only in the final write
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-6

`resolveReturnInfo` already unwraps `Response<DownloadFile>` to the inner type name, so a plain `DownloadFile` and a `Response<DownloadFile>` are recognized the same way. The wrapped body, declared `Object` by erasure, is cast back to `DownloadFile` before `writeDownload(DownloadFile)`; headers, cookies and the nullable-404 check run as for a JSON body, and only the final write is `writeDownload` instead of `writeJson`.
