### WEB-CORE-MULTIPART-1 — A request that does not honestly declare multipart/form-data with a usable boundary is a 415
- **kind:** req
- **depends:** WEB-CORE-REQUEST-12

`MultipartParser` throws `KekropUnsupportedMediaTypeException` (`415`) when the `Content-Type` is missing, when its media type (the part before the first `;`, compared ignoring case) is not `multipart/form-data`, and when it declares no `boundary` parameter or an empty one (a quoted boundary is accepted with its quotes removed).

`KekropWebRequest#contentType()` returns the whole `Content-Type` value (WEB-CORE-REQUEST-12), so this check and the `@Body` media-type decision see it uncut: `multipart/form-data; boundary="a,b"` yields the boundary `a,b`.

### WEB-CORE-MULTIPART-2 — A body that breaks the framing it declared, or cannot be read, is a 400
- **kind:** req
- **depends:** WEB-CORE-BODY-6

`KekropMultipartParseException` (`400`, via `KekropBadRequestException`, code `MALFORMED_REQUEST`) is thrown when the body ends before the closing boundary delimiter was seen (including a body with no boundary occurrence at all), when a part carries no `Content-Disposition` `name` parameter, and when reading the stream fails (the `IOException` is the cause). A read that fails because the client is below the minimum request data rate is not this `400`: it is the `408` of WEB-CORE-BODY-6; any other read failure, a connector idle timeout included, stays this `400`.

### WEB-CORE-MULTIPART-3 — The per-file and per-request hard limits are enforced while the body streams and cross to a 413
- **kind:** req

The body is read in 8192-byte chunks; after every chunk the running total is compared with `maxUploadSizePerRequestBytes` and `KekropPayloadTooLargeException` (`413`, code `CONTENT_TOO_LARGE`) is thrown once it is exceeded. A part that names a file (a `filename` parameter) is checked against `maxUploadSizePerFileBytes`: exactly once its own terminating boundary has arrived, and before that by a safe lower bound over the bytes accumulated for that part alone (content already read can only grow, so the check has no false positive), after every chunk. A single oversized file is therefore rejected within roughly one chunk of crossing its limit, without reading the rest of the body, never when the larger per-request limit is finally reached. Memory is bounded by the part currently being decoded, since consumed framing is discarded.

### WEB-CORE-MULTIPART-4 — Parts with a filename become files, the others UTF-8 text fields, and the result is looked up by name
- **kind:** req

A part with a `filename` is a file whose content type is its own `Content-Type` header or `application/octet-stream` when it has none; any other part is a text field decoded as UTF-8. Fields and files are looked up by part name, a repeated name keeps its parts in arrival order, and the maps of the result are immutable.

### WEB-CORE-MULTIPART-5 — The file handed to a controller is an in-memory UploadedFile whose content opens a fresh stream each time
- **kind:** req
- **depends:** WEB-BODY-4

The `UploadedFile` a controller receives (WEB-BODY-4) is backed by in-memory bytes already checked against the per-file limit: `fileName()` and `contentType()` as parsed, `size()` the number of content bytes, and `content()` a new stream over those bytes on every call. A consumer sees it only through the interface.

### WEB-CORE-MULTIPART-6 — Three failures have three statuses and 413 is RFC 9110's own status for an oversized payload
- **kind:** info
- **depends:** WEB-CORE-EXCEPTION-5

A different error has a different meaning: content-type mismatch `415`, a crossed hard limit `413`, broken framing `400`, never conflated. `413` is RFC 9110 section 15.5.14's status for exactly this condition. The two statuses are declared with `@StatusCode` directly on `KekropWebException` subclasses because `kekrop-web` ships no ready-made 413 or 415 (WEB-CORE-EXCEPTION-5).

### WEB-CORE-MULTIPART-7 — The parser is pure parsing and the generated dispatcher calls it when a body type carries an UploadedFile field
- **kind:** info
- **depends:** WEB-CORE-MULTIPART-3

A generated dispatcher calls the parser once it has decided at build time that a `@Body` parameter's type carries an `UploadedFile` field; the parser does only the parsing and enforces the upload limits (WEB-CORE-MULTIPART-3).

### WEB-CORE-MULTIPART-8 — The limits are enforced while streaming because buffering first would defeat the per-file limit
- **kind:** info

Buffering the whole request first, bounded only by the larger per-request limit, would let one file inflate memory past its own smaller limit before its `413` ever fired, which defeats the reason the per-file limit exists. The per-file limit is therefore checked as soon as a part's content is known to exceed it, not once the whole request has been read.

### WEB-CORE-MULTIPART-10 — A download streams through a second, blocking write path and is never held whole in memory
- **kind:** req
- **depends:** WEB-CORE-REQUEST-7, WEB-CORE-DISPATCH-4

`RequestDispatchHandler`'s byte sink always computes `Content-Length` from an already-serialized `byte[]`, which is the whole-file-in-memory promise a download must not make. The second sink copies straight to the wire through `Content.Sink.asOutputStream(response)` (a Jetty 12 `Response` is a `Content.Sink`), a plain blocking `OutputStream`, appropriate because the handler declares blocking invocation. After a clean copy it calls `callback.succeeded()`; on an `IOException` (the consumer's storage failing mid-stream, or the connection dropping) it calls `callback.failed(...)`, the "log and let the connection fail, never try to un-send" discipline of WEB-CORE-DISPATCH-4, since the buffered stream's own `close()` never signals the callback. For a `HEAD` served from a `GET` route the content is closed unread and an empty final write is made.
