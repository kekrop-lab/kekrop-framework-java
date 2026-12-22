### WEB-IDEMPOTENCY-FINGERPRINT-1 — The default execute operation takes the request target and the raw request body and stores only their SHA-256 digest
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-FINGERPRINT-2, WEB-IDEMPOTENCY-FINGERPRINT-8

Beside the route id, scope, key, keep duration and invocation, the default execute operation takes the parameters `target` (the concrete request target: the path with its resolved values and the query string, as received) and `body` (the raw request body bytes, empty when there is none). The claimed record stores the 32-byte digest of WEB-IDEMPOTENCY-FINGERPRINT-2 as the request fingerprint; neither the target nor the body is stored. The form without a fingerprint is WEB-IDEMPOTENCY-FINGERPRINT-8.

### WEB-IDEMPOTENCY-FINGERPRINT-2 — The fingerprint is the SHA-256 over the 8-byte big-endian length of the UTF-8 target, the UTF-8 target and the body bytes
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-1

The digested bytes are, in order: the length in bytes of the UTF-8 encoding of the target as an 8-byte big-endian integer, the UTF-8 bytes of the target, and the body bytes unchanged. The target is used as received, without normalisation. The length prefix keeps the encoding unambiguous: two different (target, body) pairs never produce the same digested bytes.

### WEB-IDEMPOTENCY-FINGERPRINT-3 — A committed, unexpired record with another fingerprint is refused with 422 and the code IDEMPOTENCY_KEY_REUSED, and the route does not run
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-FINGERPRINT-9, WEB-IDEMPOTENCY-FINGERPRINT-11, WEB-IDEMPOTENCY-FINGERPRINT-10

When the claim of a call with a fingerprint conflicts with a committed row whose keep-until has not passed and whose fingerprint differs from the call's, and is not the constant marker of WEB-IDEMPOTENCY-FINGERPRINT-9 (WEB-IDEMPOTENCY-FINGERPRINT-11), the route is not run and the call is refused with a problem response of status `422` and error code `IDEMPOTENCY_KEY_REUSED`. The stored row is left unchanged. A different request body, or a different concrete target under the same route id, both differ. A call without a fingerprint is never refused this way (WEB-IDEMPOTENCY-FINGERPRINT-10).

### WEB-IDEMPOTENCY-FINGERPRINT-4 — A committed, unexpired record with the same fingerprint replays
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-3, WEB-IDEMPOTENCY-EXECUTE-3

When the fingerprint of the call equals the stored one, the call replays as in WEB-IDEMPOTENCY-EXECUTE-3.

### WEB-IDEMPOTENCY-FINGERPRINT-5 — A call that waited for the first transaction is compared once that transaction commits
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-3, WEB-IDEMPOTENCY-WAIT-2, WEB-IDEMPOTENCY-FINGERPRINT-10

After the first transaction commits, a waiting call with a fingerprint compares it with the committed one: equal replays, different is refused as in WEB-IDEMPOTENCY-FINGERPRINT-3 without running the route. A waiting call without a fingerprint compares nothing and replays once the first transaction commits (WEB-IDEMPOTENCY-FINGERPRINT-10).

### WEB-IDEMPOTENCY-FINGERPRINT-6 — KekropIdempotencyKeyReusedException is a KekropWebException answering 422 with the code IDEMPOTENCY_KEY_REUSED
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-3, WEB-ERROR-6

The exception extends `KekropWebException` (WEB-ERROR-6) and carries `@StatusCode(422)` and `@ErrorCode("IDEMPOTENCY_KEY_REUSED")`, so a route that lets it escape answers the same problem response as the store's own refusal.

### WEB-IDEMPOTENCY-FINGERPRINT-7 — The target is covered because the route id is the path template, and only a digest is stored because the body may hold secrets
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-TABLE-7, WEB-IDEMPOTENCY-FINGERPRINT-8

Without the concrete target, one key sent to the same route template with two different path values would replay one response for both requests. A digest answers "same request or not" without keeping a body that may hold passwords. Even so, a fast unsalted digest of a body that holds a password is itself guessable at hash speed, which is why a route may switch the fingerprint off (WEB-IDEMPOTENCY-FINGERPRINT-8) and then nothing derived from the request is stored.

### WEB-IDEMPOTENCY-FINGERPRINT-8 — The execute operation has a form without target and body that computes and stores no request fingerprint
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-FINGERPRINT-9, WEB-IDEMPOTENCY-FINGERPRINT-2

Beside the route id, scope, key, keep duration and invocation, the store offers an overload of `execute` that takes no `target` and no `body`. Nothing derived from the request target or body is computed, held or persisted by that form; the digest of WEB-IDEMPOTENCY-FINGERPRINT-2 is not calculated, and the record gets the constant marker of WEB-IDEMPOTENCY-FINGERPRINT-9. The form with `target` and `body` (WEB-IDEMPOTENCY-FINGERPRINT-1) is the default and keeps its meaning. Everything else is shared by both forms: the transaction, the claim, the response record, the retention, the cleanup, the scoping, the refusal of `Set-Cookie` and the concurrent wait.

### WEB-IDEMPOTENCY-FINGERPRINT-9 — A record stored without a fingerprint holds the constant marker of 32 zero bytes in its request fingerprint column
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-8, WEB-IDEMPOTENCY-TABLE-6

The request fingerprint of a record stored by the form of WEB-IDEMPOTENCY-FINGERPRINT-8 is always the same 32 bytes, every one `0x00`, the width of a SHA-256 digest. It is a constant, not derived from the request, so two calls with different bodies on different keys store byte-identical values. The marker is not a digest of any request: an all-zero SHA-256 value is not computed by any input in practice, so a stored real fingerprint is never read as the marker.

### WEB-IDEMPOTENCY-FINGERPRINT-10 — A call without a fingerprint replays a committed, unexpired record of its route, scope and key whatever the record holds and the body is, and is never refused as reused
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-8, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-FINGERPRINT-5

A call of the form of WEB-IDEMPOTENCY-FINGERPRINT-8 that meets a committed row of its (route, scope, key) whose keep-until has not passed compares nothing: it replays as in WEB-IDEMPOTENCY-EXECUTE-3, and the route is not run. This holds whatever the request body of the call is, and whether the row holds the marker or a real fingerprint. `IDEMPOTENCY_KEY_REUSED` is never raised for such a call, a call that waited for the first transaction included (WEB-IDEMPOTENCY-FINGERPRINT-5).

### WEB-IDEMPOTENCY-FINGERPRINT-11 — A call with a fingerprint replays a committed, unexpired record that holds the constant marker instead of refusing it
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-9, WEB-IDEMPOTENCY-FINGERPRINT-3, WEB-IDEMPOTENCY-EXECUTE-3, WEB-IDEMPOTENCY-FINGERPRINT-1

When the call carries a fingerprint (WEB-IDEMPOTENCY-FINGERPRINT-1) and the committed, unexpired row of its (route, scope, key) holds the marker of WEB-IDEMPOTENCY-FINGERPRINT-9, the call replays as in WEB-IDEMPOTENCY-EXECUTE-3 and is not refused by WEB-IDEMPOTENCY-FINGERPRINT-3, whatever its fingerprint is. A route can therefore be switched from one form to the other on a live deployment without refusing the keys already stored.

### WEB-IDEMPOTENCY-FINGERPRINT-12 — Both forms use the existing table as it is, with no schema change and no NULL fingerprint
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-FINGERPRINT-9, WEB-IDEMPOTENCY-TABLE-3, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-FINGERPRINT-2, WEB-IDEMPOTENCY-FINGERPRINT-6

The request fingerprint column stays `NOT NULL`, which is why the form without a fingerprint stores a constant marker rather than `NULL`. A table created earlier is used without an `ALTER TABLE`, and the form with a fingerprint (WEB-IDEMPOTENCY-FINGERPRINT-1, the default) behaves by WEB-IDEMPOTENCY-FINGERPRINT-2 to WEB-IDEMPOTENCY-FINGERPRINT-6 unchanged.
