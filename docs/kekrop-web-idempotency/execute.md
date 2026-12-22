### WEB-IDEMPOTENCY-EXECUTE-1 — The execute operation claims the key, then runs the route and stores its response, all in one joinable transaction
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-12, WEB-IDEMPOTENCY-TABLE-5, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-FINGERPRINT-8

The execute operation takes a route id, a scope, a key, a keep duration, the request `target` and `body` of WEB-IDEMPOTENCY-FINGERPRINT-1 (or, in the form of WEB-IDEMPOTENCY-FINGERPRINT-8, neither), and the route invocation. It runs the claim, the route and the response record in one `joinableTransaction` (DATABASE-CORE-TRANSACTION-12) of the store's database. The claim inserts the (route, scope, key) row with no response yet; the row is invisible to other transactions until the transaction commits.

### WEB-IDEMPOTENCY-EXECUTE-2 — A first call runs the route once, stores its response and commits the route's effect and the record together
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-TABLE-6, WEB-IDEMPOTENCY-HEADERS-1

When the claim succeeds the route runs exactly once. Its status, body and the headers kept by WEB-IDEMPOTENCY-HEADERS-1 and the request fingerprint are stored in the claimed row, whose keep-until is the keep duration after the claim. The route's database effect and the row commit together and what was stored is returned: the route's status and body and the stored headers, so a first call answers exactly what a replay will.

### WEB-IDEMPOTENCY-EXECUTE-3 — A repeat of a committed, unexpired key that is not refused for its fingerprint returns the stored response and does not run the route
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-TABLE-6, WEB-IDEMPOTENCY-HEADERS-3, WEB-IDEMPOTENCY-FINGERPRINT-4, WEB-IDEMPOTENCY-FINGERPRINT-10, WEB-IDEMPOTENCY-FINGERPRINT-11

When the claim conflicts with a committed row whose keep-until has not passed and whose fingerprint matches (WEB-IDEMPOTENCY-FINGERPRINT-4), or the call has no fingerprint (WEB-IDEMPOTENCY-FINGERPRINT-10), or the row holds the constant marker (WEB-IDEMPOTENCY-FINGERPRINT-11), the route is not run and the stored status, body and headers are returned (WEB-IDEMPOTENCY-HEADERS-3). The stored row is left unchanged: a replay neither extends its keep-until nor rewrites its response.

### WEB-IDEMPOTENCY-EXECUTE-4 — A row whose keep-until has passed counts as absent and is replaced
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-2

A claim that meets a committed row whose keep-until has passed does not replay it: the row is replaced by the new claim, the route runs and its response is stored as in WEB-IDEMPOTENCY-EXECUTE-2 with a new keep-until. The replacement is part of the same transaction, so a rollback leaves the expired row as it was.

### WEB-IDEMPOTENCY-EXECUTE-5 — A Throwable from the route rolls back everything, claim included, and a retry runs the route again
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, DATABASE-CORE-TRANSACTION-5

Any `Throwable` thrown by the route invocation is rethrown unchanged (DATABASE-CORE-TRANSACTION-5) and rolls back the whole transaction: the route's database effect and the claim. Nothing is stored for the key, so a retry with the same key claims it afresh and runs the route again. A response that signals an error without throwing is a response like any other and is stored.

### WEB-IDEMPOTENCY-EXECUTE-6 — A transaction the route opens on the store's database joins the execute transaction
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, DATABASE-CORE-TRANSACTION-13, DATABASE-CORE-TRANSACTION-14

A `transaction(...)` that the route invocation opens on the store's database joins the execute transaction (DATABASE-CORE-TRANSACTION-13), so the route's effect commits or rolls back with the key record. A `Throwable` escaping a joined transaction makes the execute transaction roll back even when the route swallows it (DATABASE-CORE-TRANSACTION-14).

### WEB-IDEMPOTENCY-EXECUTE-7 — Another scope or another route with the same key is a different record and runs the route
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-2, WEB-IDEMPOTENCY-TABLE-2

A key already used under one (route, scope) does not replay under another scope or another route: the claim succeeds and the route runs.

### WEB-IDEMPOTENCY-EXECUTE-8 — A keep below one millisecond or too long to represent, or a route that returns no response, is refused with KekropIdempotencyException
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-EXECUTE-5

A zero, negative or sub-millisecond keep is refused before the transaction starts, and so is a keep that is not representable: more than `Long.MAX_VALUE / 1000` milliseconds, or one whose keep-until instant falls beyond the PostgreSQL `timestamptz` range. There is no other fixed cap. A route invocation that returns `null` is refused inside it, so the claim rolls back as in WEB-IDEMPOTENCY-EXECUTE-5 and nothing is stored.

### WEB-IDEMPOTENCY-EXECUTE-10 — The execute result tells a replay from a fresh run through its replayed accessor
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-2, WEB-IDEMPOTENCY-EXECUTE-3

The `IdempotentResponse` returned by the execute operation answers `replayed()` with `false` when the route ran in this call (WEB-IDEMPOTENCY-EXECUTE-2, a replaced expired row included) and with `true` when the stored response was returned (WEB-IDEMPOTENCY-EXECUTE-3, a waiting call that replays included). The result also carries the status, the body and the headers that were stored or replayed.

### WEB-IDEMPOTENCY-EXECUTE-9 — The execute operation cannot be called inside a transaction already bound to the thread, a joinable one included
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-EXECUTE-1, DATABASE-CORE-TRANSACTION-16

The operation checks `isTransactionBound()` (DATABASE-CORE-TRANSACTION-16) on the store's database before it opens its own joinable transaction, and when a transaction, ordinary or joinable, is bound to the calling thread it is refused with a `KekropDatabaseException` before anything is claimed. A caller therefore calls it outside any transaction of the store's database.
