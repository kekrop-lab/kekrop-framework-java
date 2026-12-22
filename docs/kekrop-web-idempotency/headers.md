### WEB-IDEMPOTENCY-HEADERS-1 — A key record stores every response header the route produced, repeated values and their order per name included, except the denylist
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-2, WEB-IDEMPOTENCY-HEADERS-2

A first call stores the header names of the route's response in the order of their first occurrence and, under each name, all its values in the order the route produced them, so no value is dropped or merged. The order of fields across different names is not preserved beyond that first-occurrence order. Only the fields named by WEB-IDEMPOTENCY-HEADERS-2 are left out. `Content-Type` and `Location` are ordinary stored headers: the record has no column of their own.

### WEB-IDEMPOTENCY-HEADERS-2 — Set-Cookie, Date, Content-Length, the hop-by-hop fields and any field named in the response's Connection header are never stored
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-HEADERS-1

The denylist is `Set-Cookie`, `Date`, `Content-Length`, the hop-by-hop fields `Connection`, `Keep-Alive`, `Proxy-Connection`, `TE`, `Trailer`, `Transfer-Encoding` and `Upgrade`, and every field whose name is listed in the response's `Connection` header. Header names compare case-insensitively, so `date` and `DATE` are both denylisted. Every other field is stored under the name the route gave it.

### WEB-IDEMPOTENCY-HEADERS-3 — A replay returns exactly the stored headers with the stored status and body
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-HEADERS-1

A repeat answered from a committed record returns the stored headers in their stored order, repeated values included, together with the stored status and body. It adds no header of the store's own to them and never returns a header that was not stored.

### WEB-IDEMPOTENCY-HEADERS-4 — A response carrying Set-Cookie is refused with 500 and the code IDEMPOTENCY_RESPONSE_SET_COOKIE, and everything rolls back
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-5, WEB-IDEMPOTENCY-HEADERS-2

When the route's response carries a `Set-Cookie` header, the execute operation rolls back the whole transaction as in WEB-IDEMPOTENCY-EXECUTE-5, so the route's database effect and the claim are gone and nothing is stored. It logs the refusal at error level through `KekropLogger`, naming the route, and the request fails with a problem response of status `500` and error code `IDEMPOTENCY_RESPONSE_SET_COOKIE`. A retry with the same key runs the route again.

### WEB-IDEMPOTENCY-HEADERS-5 — KekropIdempotencyCookieException is a KekropWebException answering 500 with the code IDEMPOTENCY_RESPONSE_SET_COOKIE
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-HEADERS-4, WEB-ERROR-6

The exception extends `KekropWebException` (WEB-ERROR-6) and carries `@StatusCode(500)` and `@ErrorCode("IDEMPOTENCY_RESPONSE_SET_COOKIE")`, so a route that lets it escape answers the same problem response as the store's own refusal.

### WEB-IDEMPOTENCY-HEADERS-7 — A stored header whose name or value contains NUL, CR or LF is refused with KekropIdempotencyException before any write, and everything rolls back
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-HEADERS-1, WEB-IDEMPOTENCY-EXECUTE-5

A header kept by WEB-IDEMPOTENCY-HEADERS-1 whose name or value holds a NUL, CR or LF character is refused before anything is written, with a `KekropIdempotencyException` that names the header; a name holding such a character is masked in the message. The whole transaction rolls back as in WEB-IDEMPOTENCY-EXECUTE-5 and nothing is stored. A denylisted header is not examined.

### WEB-IDEMPOTENCY-HEADERS-6 — A route that sets a cookie must not use the store
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-HEADERS-4

A replay would hand the cookie set for one client to every client repeating the key, and a replay that dropped it would answer differently from the first call; the store therefore refuses the response instead of storing or dropping `Set-Cookie`.
