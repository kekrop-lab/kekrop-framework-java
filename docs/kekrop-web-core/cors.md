### WEB-CORE-CORS-1 — CorsPolicy answers an allowed origin with its Access-Control headers and every other origin with none
- **kind:** req

`CorsPolicy.corsHeaders(origin)` is empty unless the origin is allowed. The configured list containing `*` yields `Access-Control-Allow-Origin: *`; otherwise the list containing the exact origin string (a case-sensitive match against `corsAllowedOrigins`) yields that configured string; an empty list forbids every origin. The request's own `Origin` value is never substituted in as a convenience. `Access-Control-Allow-Credentials: true` is added only when `corsAllowCredentials` is `true` and the origin is allowed, and `Vary: Origin` whenever the value is not the static `*`, so a cache in front never serves one origin's headers to another.

### WEB-CORE-CORS-2 — A preflight adds the derived methods, the declared headers and the max age, and is empty for a disallowed origin
- **kind:** req

`CorsPolicy.preflightHeaders(origin, allowedVerbs)` returns an empty map when `corsHeaders(origin)` is empty. Otherwise it returns those headers plus `Access-Control-Allow-Methods` (the verb names sorted and joined by `, `; omitted when the verb set is empty), `Access-Control-Allow-Headers` (the declared header names sorted and joined by `, `; omitted when nothing was declared) and `Access-Control-Max-Age` (`corsMaxAgeSeconds`, always).

### WEB-CORE-CORS-3 — A genuine preflight is answered 204 directly before routing and never reaches a consumer's own OPTIONS handler
- **kind:** req
- **depends:** WEB-CORE-ROUTE-9, WEB-CORE-REGISTRAR-3, WEB-CORE-DISPATCH-2

An `OPTIONS` request carrying both `Origin` and `Access-Control-Request-Method` is answered by `RequestDispatchHandler` ahead of `RouteTable.match`, with status `204`, no body and the `preflightHeaders` computed from `RouteTable#allowedVerbsForPath` and the aggregated declared header names (WEB-CORE-ROUTE-9, WEB-CORE-REGISTRAR-3). It is never routed through the table, so it cannot fight a consumer's explicit `@Options` handler over the same request. An ordinary `OPTIONS` request without `Access-Control-Request-Method` gets the table's own answer (WEB-CORE-DISPATCH-2).

### WEB-CORE-CORS-4 — Every other request with an Origin gets the allowed origin's headers on its response and is never refused over a disallowed Origin
- **kind:** req
- **depends:** WEB-CORE-CORS-17

When an `Origin` header is present, `corsHeaders(origin)` is put on the response before routing, so the headers appear on error responses too. A disallowed origin gets an ordinary response with the same status and body and no `Access-Control-*` header, for an ordinary request and for a preflight alike; a request with no `Origin` is unaffected. The configured exposed headers (WEB-CORE-CORS-17) are among the headers an allowed origin's response carries.

### WEB-CORE-CORS-5 — Origins, credentials, max age and exposed headers are hand-configured while the verbs and headers are derived, and everything is forbidden by default
- **kind:** info
- **depends:** WEB-CORE-REGISTRAR-3, WEB-CORE-CONFIG-5, WEB-CORE-CORS-17

The allowed verbs come from the route table and the allowed headers from the declared header groups (WEB-CORE-REGISTRAR-3), so nobody hand-maintains either list. The default is everything forbidden (an empty origin list); `*` together with credentials is a startup error behind a flag that defaults to erroring (WEB-CORE-CONFIG-5). The exposed-header list is empty by default, so nothing is exposed until it is configured (WEB-CORE-CORS-17).

### WEB-CORE-CORS-6 — The server never refuses a request over its Origin because CORS is a browser-side mechanism
- **kind:** info

`curl` and Postman ignore CORS entirely; this runtime's only lever is which headers it sends, never a different status code or a blocked response body. `CorsPolicy` decides which `Access-Control-*` headers to send, never which requests are allowed.

### WEB-CORE-CORS-7 — Returning the matched configured origin string is standard CORS practice and not the forbidden unconditional echo
- **kind:** info
- **depends:** WEB-CORE-CORS-1

Accepting any origin by echoing it is the forbidden pattern: it means anyone may call your API with the user's cookies. `Access-Control-Allow-Origin` carries at most one value, so a multi-origin allow-list must return the matched, already hand-configured string.

### WEB-CORE-CORS-8 — The preflight asks about the browser's follow-up request, so the allowed verbs come from allowedVerbsForPath
- **kind:** info
- **depends:** WEB-CORE-ROUTE-9

`match(path, OPTIONS)` cannot supply the verbs once a consumer registers `OPTIONS` (it returns a handled match without an allowed set), and the preflight is not about the `OPTIONS` request that carries it. `RouteTable` therefore offers `allowedVerbsForPath(String)`, deliberately independent of `match`'s per-verb dispatch (WEB-CORE-ROUTE-9).

### WEB-CORE-CORS-9 — SocketOriginPolicy allows a missing Origin, the server's own host and port, and otherwise only what CorsPolicy would allow
- **kind:** req

`SocketOriginPolicy.isAllowed(origin, requestHost, effectiveScheme)`, in order: no `Origin` is allowed (not browser-mediated, so refusing buys nothing); an `Origin` whose lower-cased host and explicit port equal those of the inbound `Host` header is allowed with no configuration (before the comparison an absent port, on the `Origin` and on the `Host` authority alike, resolves to the default port of the `Origin`'s scheme, `https` to 443 and `http` to 80; an `Origin` scheme with no known default port keeps the port as written; a different port is still not the same origin); a missing `Host` header is never the same origin; anything else is allowed exactly when `CorsPolicy.corsHeaders(origin)` is non-empty (the configured list or its wildcard). When `effectiveScheme` is non-null the same-origin rule additionally requires the `Origin`'s scheme to equal it ignoring case; when it is `null` the scheme is never compared. No second, socket-specific allow-list setting exists.

### WEB-CORE-CORS-10 — A disallowed Origin on a handshake is refused with a 403 problem before the address is matched and no connection opens
- **kind:** req

`SocketDispatchHandler` checks `Origin` first and answers a disallowed one with `ProblemDetails.of(403, "Forbidden", "Origin '<origin>' is not allowed to open a socket connection to this server.", "FORBIDDEN")` (the code `KekropForbiddenException` carries; the only `403` this module produces), content type `application/problem+json; charset=UTF-8`. The client's handshake fails with the real `403` response and never yields a `WebSocket`.

### WEB-CORE-CORS-11 — The handshake rule is a new class because it differs from CorsPolicy's rule and an empty default list would refuse every same-origin socket
- **kind:** info

A browser always sends `Origin` on a handshake while an ordinary same-origin HTTP call is never CORS-checked, so reusing `CorsPolicy`'s configured list verbatim would have refused a same-origin socket on every deployment that never configured CORS, most of them. The same-host exception has no HTTP-CORS analogue, so folding it into `CorsPolicy` would blur two rules behind one name. `SocketOriginPolicy` wraps one `CorsPolicy` instance (built once in `prepare`), so the configured origin list keeps one authoritative source. A deployment wanting a cross-origin front end to open sockets configures `corsAllowedOrigins` exactly as for ordinary CORS.

### WEB-CORE-CORS-12 — A browser applies no same-origin or CORS check to a WebSocket handshake, so the server is the only place the check can happen
- **kind:** info
- **depends:** WEB-CORE-CORS-9, WEB-CORE-CORS-10

A browser refuses a cross-origin `fetch` or XHR the server has not opted in to, but a WebSocket handshake it simply connects, sending the user's cookies. The server therefore checks `Origin` itself on every handshake (WEB-CORE-CORS-9, WEB-CORE-CORS-10).

### WEB-CORE-CORS-13 — Ignoring the scheme is the default and an accepted trade-off in both directions, with an operator mitigation
- **kind:** info

`Origin` always carries a scheme and the inbound `Host` never does, and a server behind a TLS-terminating proxy commonly sees plain HTTP for a handshake the browser made over `https`; comparing schemes would refuse a genuine same-origin socket in exactly that ordinary shape. The cost: `Origin: http://example.com` is treated as the same origin as `https://example.com` whenever `Host` says `example.com`, which a browser itself never conflates. It admits one attacker class: someone with network position (open Wi-Fi, ARP spoofing, the window before HSTS engaged) serving a plain-`http` page that opens a `wss://` socket here. A `Secure` cookie does not close it, since the allowed handshake is itself over `wss`. Operator mitigation: serve HSTS with a long `max-age`, or force an `http` to `https` redirect at the edge.

### WEB-CORE-CORS-15 — While web.trusted-proxies is configured the stricter scheme check is adopted, fed by the resolved scheme of a trusted peer
- **kind:** info
- **depends:** WEB-CORE-CORS-9, WEB-CORE-CORS-13, WEB-CORE-PROXY-4

`SocketOriginPolicy#isAllowed` takes the third argument `effectiveScheme`, the resolved scheme (`KekropWebRequest#scheme()`, from `X-Forwarded-Proto` or `proto=` of `Forwarded`, `null` unless the socket peer is trusted and declared one, WEB-CORE-PROXY-4), and the same-origin check additionally requires the `Origin`'s scheme to equal it, recovering the attacker class of WEB-CORE-CORS-13 in exactly the deployment shape that makes the value trustworthy. With the default empty list the scheme is never compared and the mitigation guidance of WEB-CORE-CORS-13 stays the right advice.

### WEB-CORE-CORS-16 — A refused handshake fails at the handshake and is never a connection that opens and is then closed
- **kind:** info

By the time a connection has opened, the handshake has already handed the client's cookies to the server, and closing it afterwards would not undo that. The refusal uses the same "answer directly, then return `null`" shape as the address-not-found `404`, through the shared `writeProblem` helper.

### WEB-CORE-CORS-17 — A non-empty corsExposedHeaders list adds Access-Control-Expose-Headers to every non-preflight response to an allowed origin
- **kind:** req
- **depends:** WEB-CORE-CORS-1, WEB-CORE-CORS-2, WEB-CORE-CORS-4, WEB-CORE-CONFIG-18

When `corsExposedHeaders` (key `web.cors-exposed-headers`, default empty, WEB-CORE-CONFIG-18) is non-empty, every response to a non-preflight request whose `Origin` is allowed (WEB-CORE-CORS-1) carries `Access-Control-Expose-Headers` with the configured names joined by `, ` in configuration order, next to the other `Access-Control-*` headers of WEB-CORE-CORS-4, error responses (`ProblemDetails`, any status) included, so a header such as `Retry-After` on a `429` is readable by the browser script. The header is never sent for a disallowed origin, for a request without `Origin`, on a preflight answer (WEB-CORE-CORS-2) or when the list is empty.
