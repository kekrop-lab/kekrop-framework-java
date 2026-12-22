### WEB-BODY-1 — @Body is a parameter-level marker with no members
- **kind:** req

`@Body` targets only `PARAMETER`, has `RetentionPolicy.CLASS` and declares no member.

### WEB-BODY-3 — The body type's own shape decides JSON versus multipart and a mismatching content type is 415
- **kind:** info
- **depends:** WEB-CORE-MULTIPART-1

A body type carrying an `UploadedFile` field accepts a `multipart/form-data` request; one without any accepts `application/json`. A content type that disagrees with the resolved shape answers `415`. There is no third body kind: the system accepts no form-urlencoded body and offers no raw-stream body.

### WEB-BODY-4 — UploadedFile is a stream-based interface exposing name, content type, size and a content stream
- **kind:** req
- **depends:** WEB-CORE-MULTIPART-5

`UploadedFile` is a public interface with `@NotNull String fileName()` (as the client's `Content-Disposition` part named it), `@NotNull String contentType()` (the declared MIME type), `long size()` (bytes) and `@NotNull InputStream content() throws IOException`. It has no `byte[]` accessor. This module carries no implementation; `kekrop-web-core` constructs the instance handed to a controller (WEB-CORE-MULTIPART-5).

### WEB-BODY-7 — DownloadFile is a final, consumer-constructed, stream-based value
- **kind:** req
- **depends:** WEB-CORE-REQUEST-7

`DownloadFile` is a final class constructed by the consumer's route handler method and returned like any other body; its content is a stream. `size` is the byte count, and a negative value is accepted and means genuinely unknown (no `Content-Length` is then sent, WEB-CORE-REQUEST-7).

### WEB-BODY-9 — @MaxBodySize is a method-level annotation with one mandatory byte count
- **kind:** req

`@MaxBodySize` targets only `METHOD`, has `RetentionPolicy.CLASS` and declares exactly one member, `long value()`, with no default.

### WEB-BODY-10 — @MaxBodySize replaces the non-multipart body cap for its one route, in either direction
- **kind:** info
- **depends:** WEB-CORE-BODY-1

It overrides `KekropWebConfig#maxBodySizeBytes()` (`web.max-body-size-bytes`, default 1 MiB) for that route only, larger or smaller; a route without it keeps the global value. The build-time handler resolves it into the optional per-route argument of `RouteTable.Builder#route(...)`; `kekrop-web-core` enforces the effective limit (a declared `Content-Length` above it is refused before the body is read, a body without declared length is cut the instant the total crosses it), answering `413` with code `CONTENT_TOO_LARGE`. This module only declares the annotation.

### WEB-BODY-11 — The value must be strictly positive, checked at build time by the handler and not by the annotation
- **kind:** info
- **depends:** WEB-CORE-ROUTE-7

A byte count has no honest reading otherwise. The annotation performs no validation of its own, the same division of labour `@Query#def()` and `@Example` already use for a build-checked member. The runtime route table also rejects a non-positive per-route value at registration (WEB-CORE-ROUTE-7).

### WEB-BODY-12 — @MaxBodySize never applies to a multipart route and fails the build there
- **kind:** info
- **depends:** WEB-CORE-MULTIPART-3

A multipart body is governed by its own independently configured per-file and per-request upload limits (WEB-CORE-MULTIPART-3), never by the non-multipart cap or by this annotation. On a route whose `@Body` type binds a multipart request there is no honest target to override, so `kekrop-web-handler` fails the build.

### WEB-BODY-13 — @StrictBody is a type-level opt-in marker with no members
- **kind:** req
- **depends:** WEB-BODY-11

`@StrictBody` targets only `TYPE`, has `RetentionPolicy.CLASS` and declares no member. It marks a record, a plain DTO class or a `@Variants` interface as strict: a marked type is strict together with every DTO and union reachable below it in a body, and there is no per-route or global switch. The annotation performs no validation of its own, the same division of labour WEB-BODY-11 states: its meaning and where it is refused belong to the build-time handler.
