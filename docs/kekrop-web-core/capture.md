### WEB-CORE-CAPTURE-1 — A ResponseCapture hands out a response facade that records what is written and sends nothing
- **kind:** req
- **depends:** WEB-CORE-REQUEST-6, WEB-CORE-REFUSAL-5

`ResponseCapture` (package `org.kekrop.web.core.server`) is created with no argument and its `response()` is a `KekropWebResponse` whose `status`, `header`, `cookie`, `writeJson`, `writeProblem`, `writeRefusal` (WEB-CORE-REFUSAL-5), `writeEmpty` and `writeRawJson` record into the capture instead of the wire. A `writeRefusal` whose body cannot be built records nothing. The facade keeps the write-once rule of WEB-CORE-REQUEST-6: a second write of any kind fails fast. The capture is read after the write, through `status()`, `headers()` and `body()`.

### WEB-CORE-CAPTURE-2 — The captured headers keep repeated values and first-occurrence order, and a cookie is captured as a Set-Cookie header
- **kind:** req
- **depends:** WEB-CORE-CAPTURE-1

`headers()` returns a read-only map from header name to all values in the order written: the names in the order of their first occurrence, a repeated value never merged or dropped, and names that differ only in case collected under the first spelling. Every header the write methods set implicitly (`Content-Type` of `writeJson`, `writeRawJson`, `writeProblem` and `writeRefusal`, the last two with the problem content type) is in it. A `cookie(...)` is captured as a value under `Set-Cookie`, never in a separate collection, so a store that refuses `Set-Cookie` sees every cookie.

### WEB-CORE-CAPTURE-3 — The captured body is the exact bytes the write produced, read as UTF-8 text, and absent for an empty write
- **kind:** req
- **depends:** WEB-CORE-CAPTURE-1

`body()` is the UTF-8 text of the bytes `writeJson`, `writeRawJson`, `writeProblem` or `writeRefusal` would have sent, serialized once, so what is captured is what a real write would send. It is `null` when the response was finished with `writeEmpty` or nothing was written. `status()` is the status last set through `status(...)`, `writeProblem` or `writeRefusal`, and `200` when none was set.

### WEB-CORE-CAPTURE-4 — A streamed download cannot be captured and is refused
- **kind:** req
- **depends:** WEB-CORE-CAPTURE-1, WEB-HANDLER-IDEMPOTENT-14

`writeDownload` on a capturing response throws `UnsupportedOperationException` and records nothing: a stream of unknown length is neither kept in a record nor read twice, so a route that answers with a `DownloadFile` cannot be run under a capture. The build refuses such an `@Idempotent` route (WEB-HANDLER-IDEMPOTENT-14); this refusal is the guard behind it.

### WEB-CORE-CAPTURE-5 — writeStored sends a recorded status, headers and body exactly and adds no header of its own
- **kind:** req
- **depends:** WEB-CORE-REQUEST-6, WEB-CORE-CAPTURE-2, WEB-CORE-CAPTURE-3

`KekropWebResponse.writeStored(int status, Map<String, List<String>> headers, String body)` sets the status, sends every header in the order of the map with every value of a name in order, and writes the body as its UTF-8 bytes, a `null` body writing none. It sets no `Content-Type` and no other header, so a stored `Content-Type` is sent once. It is write-once like every write (WEB-CORE-REQUEST-6) and runs through the same write path, so the transport-level `Content-Length` is computed as for any response.

### WEB-CORE-CAPTURE-6 — The capture is in kekrop-web-core so that a generated wrapper can store a response without the web runtime knowing the store
- **kind:** info
- **depends:** WEB-CORE-CAPTURE-1, WEB-IDEMPOTENCY-STRUCTURE-2

The store depends on `kekrop-web-core` (WEB-IDEMPOTENCY-STRUCTURE-2) and never the reverse, and the produced response is only known to the code that writes it. The capture and `writeStored` are therefore the whole of the seam: the dispatcher captures, hands the captured status, body and headers to the store, and writes what comes back.
