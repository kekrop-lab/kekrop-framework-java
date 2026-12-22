### WEB-CORE-REQUEST-1 — KekropWebRequest exposes the verb, decoded path, bindings, query, headers, cookies, body, resolved address, scheme and config
- **kind:** req
- **depends:** WEB-CORE-PROXY-3

A request exposes the verb, the decoded path, the path variables, the query parameters, the headers, the cookies, the body stream, the resolved client address (WEB-CORE-PROXY-3), the resolved effective scheme (or `null`) and the server's config. Header names are matched case-insensitively; cookie and query-parameter names are matched exactly (a cookie name per RFC 6265 section 4.1.1, a query name simply being part of the URI), the one place the two facades are not symmetric.

### WEB-CORE-REQUEST-2 — The request and response facades hold no Jetty type at all, not even privately
- **kind:** info
- **depends:** WEB-CORE-SOCKET-7

`RequestDispatchHandler` extracts every request value (verb, decoded path, query, headers normalized to lower case, cookies, body stream, remote address) into plain Java values before constructing `KekropWebRequest`, and supplies `KekropWebResponse` with plain functional callbacks that close over the live Jetty response and callback. This is stronger than "nothing public leaks": neither class needs a running server or a hand-written fake of a multi-method Jetty interface. The socket connection follows the same discipline (WEB-CORE-SOCKET-7).

### WEB-CORE-REQUEST-3 — writeJson serializes the body with KekropJson and sets the JSON content type
- **kind:** req
- **depends:** WEB-CORE-JSON-2

`writeJson(Object)` sets `Content-Type: application/json; charset=UTF-8` and writes the `KekropJson` serialization of the body; if serialization fails (WEB-CORE-JSON-2) nothing is written and the response is not marked written.

### WEB-CORE-REQUEST-4 — writeProblem takes the status from the problem and sets the problem content type
- **kind:** req

`writeProblem(ProblemDetails)` sets the response status to `problem.status()`, `Content-Type: application/problem+json; charset=UTF-8` and writes the `KekropJson` serialization of the problem.

### WEB-CORE-REQUEST-5 — writeEmpty sends no body and writeRawJson writes finished JSON bytes verbatim without KekropJson
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-16

`writeEmpty()` writes zero bytes. `writeRawJson` sets `Content-Type: application/json; charset=UTF-8` identically to `writeJson` and writes the given bytes unchanged through the same write-once path (WEB-CORE-DOCUMENT-16).

### WEB-CORE-REQUEST-6 — A response may be written once and a second write of any kind fails fast
- **kind:** req

After any of `writeJson`, `writeProblem`, `writeRefusal`, `writeEmpty`, `writeRawJson`, `writeStored` and `writeDownload` a further write of any of them throws `IllegalStateException` (`a response may only be written once`). A fail-fast guard, never an overwrite; `status`, `header` and `cookie` before the write do not count as a write.

### WEB-CORE-REQUEST-7 — writeDownload sets the type, an attachment disposition and the length when known, then streams the content
- **kind:** req
- **depends:** WEB-CORE-MULTIPART-10

`writeDownload` sets `Content-Type` from the file, `Content-Disposition: attachment; filename="<name>"` with a backslash or double quote in the name escaped by a backslash, and `Content-Length` from the file's size only when it is not negative (otherwise none is sent and Jetty falls back to chunked transfer encoding), before the stream is touched; it then copies the content stream to the wire without buffering it whole in the heap (WEB-CORE-MULTIPART-10).

### WEB-CORE-REQUEST-8 — The automatic HEAD body suppression is transparent to a handler
- **kind:** req
- **depends:** WEB-CORE-ROUTE-6

For a `HEAD` served from a `GET` route the handler runs unchanged and writes as usual; the byte sink still sets the `Content-Length` of the true body but sends zero bytes, and a download's content stream is closed unread, so a consumer's storage layer is never asked to produce bytes nobody will receive.

### WEB-CORE-REQUEST-9 — Each request carries the configuration of the server that accepted it
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-17

`KekropWebRequest#config()` returns exactly the `KekropWebConfig` the responding `KekropWeb` was prepared with, for HTTP requests and for a socket connect request alike. Two concurrently running runtimes configured with different limits each answer with only their own, never the other's. The reach exists for generated code (a multipart binding needs the live per-file and per-request upload limits, and `PageQuery` binding needs `pageSizeMax`, WEB-CORE-PROBLEM-17) that is static and closes over nothing.

### WEB-CORE-REQUEST-10 — The configuration reach rides on the request and not on a static anchor or an extra handle parameter
- **kind:** info
- **depends:** WEB-CORE-REQUEST-9, WEB-CORE-LIFECYCLE-6

A single unnamed static anchor cannot give each coexisting runtime its own view (WEB-CORE-LIFECYCLE-6). The config a route needs is a property of the one request being served (which server accepted it), so it is carried on the request: `KekropWebHandler#handle` takes no third parameter, and the value is necessarily the one in force now because each handler reads its own `config` field at the moment it builds the request.

### WEB-CORE-REQUEST-11 — Query, header and cookie extraction is one shared helper used by both Jetty-facing handlers
- **kind:** info
- **depends:** WEB-CORE-PROXY-7

The extraction is factored out of `RequestDispatchHandler` so `SocketDispatchHandler`'s connect-time request never duplicates it. A `ServerUpgradeRequest` is a Jetty `Request`, so the extraction applies unchanged to a handshake, which is what lets the same parameter groups work at connect time. The small header-combining step is duplicated in each handler instead (WEB-CORE-PROXY-7).

### WEB-CORE-REQUEST-12 — A request header is read as its whole field value, query values by name in arrival order, and a repeated cookie name keeps its last value
- **kind:** req
- **depends:** WEB-CORE-REQUEST-1, WEB-CORE-REQUEST-11, WEB-GROUP-3

The headers of a request are collected under their lower-case name, one entry per field line, in arrival order. `KekropWebRequest#header(name)` returns the whole field value as received, never cut at a comma: `Accept-Language: de, ru;q=0.9` gives `de, ru;q=0.9`, `User-Agent: Mozilla/5.0 (KHTML, like Gecko)` gives `Mozilla/5.0 (KHTML, like Gecko)`. A header sent on several lines gives the values of every line joined with `", "` in arrival order (RFC 9110 section 5.3). An absent header is `null`, an empty-valued one is `""` (WEB-GROUP-3); the value is not trimmed or unquoted.

The query parameters are an immutable map from name to the list of all values of that name, in arrival order. When the `Cookie` header repeats a cookie name, the last value wins. All three maps are immutable.

### WEB-CORE-REQUEST-13 — headers(name) returns every comma-separated item of every header line in arrival order, a comma inside a quoted string not splitting an item
- **kind:** req
- **depends:** WEB-CORE-REQUEST-12

`KekropWebRequest#headers(name)` returns every item of every field line in arrival order, split at commas by Jetty's `QuotedCSV` as `HttpField#getValueList()` applies it (RFC 9110 section 5.6.1; measured on Jetty 12.0.39). Each field line is parsed on its own and the item lists are concatenated. `X: "a, b", c` gives `a, b` and `c`; `Accept-Language: de` and `Accept-Language: ru;q=0.9` on two lines give `de` and `ru;q=0.9`. An absent header gives an empty list. A header sent with an empty value also gives an empty list while `header(name)` is `""`. The treatment of quotes and whitespace inside an item is the next fact.

### WEB-CORE-REQUEST-14 — An item of headers(name) loses its surrounding whitespace, its double quotes and backslash escapes, and an empty item is dropped
- **kind:** req
- **depends:** WEB-CORE-REQUEST-13

Measured on Jetty 12.0.39 `QuotedCSV` (`HttpField#getValueList()`):
- Space and tab around an item are removed: `  a  ,b  ` gives `a` and `b`.
- Double quotes are removed, around the whole item and embedded alike, the text between them kept with its spaces: `"a, b"` gives `a, b`, `a;x="1,2"` gives `a;x=1,2`, `x"y,z"w` gives `xy,zw`.
- Inside quotes a backslash escapes the next character and is dropped: `"a\"b"` gives `a"b`, `"a\\b"` gives `a\b`, `"a\nb"` gives `anb`.
- An empty item is dropped: `a,,b` and `a, "", b` give `a` and `b`; `,`, `""` and the empty value give no item.
- An unterminated quote runs to the end of the value: `"unterminated, x` gives the one item `unterminated, x`.

### WEB-CORE-REQUEST-15 — target() returns the request target as received: the encoded path and the raw query string
- **kind:** req
- **depends:** WEB-CORE-REQUEST-1

`KekropWebRequest#target()` returns the path of the request line exactly as received, percent-encoding and a trailing slash untouched, followed by `?` and the raw query string exactly as received when the request has a query. A request with no query has no `?`. The path variables and the decoded path of WEB-CORE-REQUEST-1 are unchanged, so no value is derived from the target by decoding.

### WEB-CORE-REQUEST-16 — writeRefusal, like writeProblem and writeJson, applies status and header before the write-once check throws, while writeStored checks first
- **kind:** info
- **depends:** WEB-CORE-REQUEST-6, WEB-CORE-REFUSAL-5, WEB-CORE-CAPTURE-5

On a response that is already written, `writeProblem` and `writeRefusal` still set the status and the `Content-Type`, and `writeJson`, `writeRawJson` and `writeDownload` still add their `Content-Type` (and, for a download, its other headers), before the write-once guard throws `IllegalStateException` (WEB-CORE-REQUEST-6), so the refused call may have changed the recorded status or added a header. `writeEmpty` changes nothing. `writeStored` checks first and changes nothing when it is refused (WEB-CORE-CAPTURE-5). The write-once guarantee is that the body is sent once; a caller must not rely on the status and headers staying unchanged after a refused second write.
