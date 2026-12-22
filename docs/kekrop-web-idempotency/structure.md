### WEB-IDEMPOTENCY-STRUCTURE-1 — kekrop-web-idempotency is a runtime module holding the Idempotency-Key store and its logic as a plain Java API
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1

`kekrop-web-idempotency` ships into the application. It holds the durable key store, the execute operation that claims a key, replays or runs a route and stores its response, and the expiry cleanup. It has no HTTP annotation of its own: the callers of the execute operation (a generated route wrapper or hand-written code) are outside it. Where the module logs, it logs only through `KekropLogger` (FRAMEWORK-LOGGING-1).

### WEB-IDEMPOTENCY-STRUCTURE-2 — kekrop-web-idempotency depends on kekrop-web-core, kekrop-database-core and kekrop-scheduler
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-STRUCTURE-1

Direct dependencies on `kekrop-*` modules: `kekrop-web-core` (the problem response of a refused request), `kekrop-database-core` (the store and the joinable transaction) and `kekrop-scheduler` (the cleanup job). The store lives in this module and not in `kekrop-web-core` so that the web runtime takes no dependency on the database feature.
