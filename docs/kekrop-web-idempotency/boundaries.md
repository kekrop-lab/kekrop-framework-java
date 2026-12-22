### WEB-IDEMPOTENCY-BOUNDARIES-1 — Effects outside the store's database are not part of the transaction and repeat when a rolled-back call is retried
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-EXECUTE-5, DATABASE-CORE-TRANSACTION-15

Mail, outbound HTTP calls and the work done on another named `KekropDatabase` (DATABASE-CORE-TRANSACTION-15) are not covered by the execute transaction. When the transaction rolls back (WEB-IDEMPOTENCY-EXECUTE-5) and the client retries, such an effect that already happened happens again.

### WEB-IDEMPOTENCY-BOUNDARIES-2 — A route whose response carries secrets must not opt in
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-TABLE-6, WEB-IDEMPOTENCY-HEADERS-4

The response body and the stored headers are kept as they are in the table (WEB-IDEMPOTENCY-TABLE-6) and replayed to every repeat, so a route whose response carries secrets such as tokens must not use the store. The module does not detect such a response, except that it refuses a `Set-Cookie` header (WEB-IDEMPOTENCY-HEADERS-4).

### WEB-IDEMPOTENCY-BOUNDARIES-3 — On a route with no authenticated scope the response must carry nothing sensitive
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-EXECUTE-3

Without an authenticated scope the key alone selects the record, so a client that reuses a fixed key receives the response stored for another client (WEB-IDEMPOTENCY-EXECUTE-3). Such a route's response must therefore carry nothing sensitive.

### WEB-IDEMPOTENCY-BOUNDARIES-4 — A repeat with a fingerprint is answered with the stored response only when its request target and body match, and no other part of the request is compared
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-3, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-FINGERPRINT-10

With a fingerprint, a repeat with the same key and a different request target or body is refused (WEB-IDEMPOTENCY-FINGERPRINT-3), not answered with the stored response (WEB-IDEMPOTENCY-EXECUTE-3). Without a fingerprint nothing of the request is compared and the stored response is returned (WEB-IDEMPOTENCY-FINGERPRINT-10). Request headers other than the key are not compared.
