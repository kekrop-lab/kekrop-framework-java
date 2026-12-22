### WEB-IDEMPOTENCY-WAIT-1 — A concurrent call with the same triple waits for the first transaction to end
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-TABLE-2

While the first transaction that claimed a (route, scope, key) is open, a second call with the same triple waits on the unique index (WEB-IDEMPOTENCY-TABLE-2) until that transaction ends. The module takes no lock of its own: the database does the waiting.

### WEB-IDEMPOTENCY-WAIT-2 — After the first commits the waiting call replays or is refused by its fingerprint, after it rolls back the waiting call runs the route itself
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-WAIT-1, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-EXECUTE-5, WEB-IDEMPOTENCY-FINGERPRINT-5, WEB-IDEMPOTENCY-FINGERPRINT-10

When the first transaction commits and the waiting call has the same fingerprint, it returns the stored response without running the route (WEB-IDEMPOTENCY-EXECUTE-3), so two concurrent identical calls with one key run the route exactly once and both return the same response; a different fingerprint is refused (WEB-IDEMPOTENCY-FINGERPRINT-5), and a call without a fingerprint replays (WEB-IDEMPOTENCY-FINGERPRINT-10). When it rolls back (WEB-IDEMPOTENCY-EXECUTE-5), the waiting call claims the key and runs the route itself.

### WEB-IDEMPOTENCY-WAIT-3 — A wait past the configured timeout is refused with 409 and the code IDEMPOTENCY_KEY_IN_PROGRESS
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-WAIT-1, WEB-IDEMPOTENCY-CONFIG-1

The wait is bounded by the key `wait-timeout-seconds` (WEB-IDEMPOTENCY-CONFIG-1, default 10 seconds). When the first transaction is still open at the end of it, the waiting call is refused with a problem response of status `409` and error code `IDEMPOTENCY_KEY_IN_PROGRESS`. The route is not run and nothing is stored for the waiting call; the first transaction is not disturbed.

### WEB-IDEMPOTENCY-WAIT-4 — The bound is a transaction-local lock timeout and its expiry, SQLSTATE 55P03, becomes KekropIdempotencyInProgressException
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-WAIT-3, WEB-IDEMPOTENCY-TABLE-8

A call issues three statements of its own. The first reads the previous `lock_timeout` and sets it to the configured wait for the call's transaction only. The claim `INSERT` also puts the previous value back once it has finished, so the route's statements are not bound by the wait. The third is the `UPDATE` that stores the response on a first call or the `SELECT` that reads it on a replay. A lock timeout (SQLSTATE `55P03`) while claiming is turned into `KekropIdempotencyInProgressException`; the exception rolls the waiting transaction back.

### WEB-IDEMPOTENCY-WAIT-5 — KekropIdempotencyInProgressException is a KekropWebException answering 409 with the code IDEMPOTENCY_KEY_IN_PROGRESS
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-WAIT-3, WEB-ERROR-6

The exception extends `KekropWebException` (WEB-ERROR-6) and carries `@StatusCode(409)` and `@ErrorCode("IDEMPOTENCY_KEY_IN_PROGRESS")`, so a route that lets it escape answers the same problem response as the store's own refusal.
