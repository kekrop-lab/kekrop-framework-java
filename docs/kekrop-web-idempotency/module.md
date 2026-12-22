### WEB-IDEMPOTENCY-MODULE-1 — KekropIdempotencyModule.store() returns the store the module opened at startup and refuses before that
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-STRUCTURE-1, WEB-IDEMPOTENCY-TABLE-3

The static method `KekropIdempotencyModule.store()` returns the one `KekropIdempotencyStore` that the module's initialisation opened (WEB-IDEMPOTENCY-TABLE-3), the same instance on every call, so a caller such as a generated route wrapper needs no configuration of its own. Called before the module has been initialised, it throws a `KekropIdempotencyException` whose message says that the module `kekrop-web-idempotency` is not initialised yet and names the startup order as the cause. A failed initialisation leaves no store behind.

### WEB-IDEMPOTENCY-MODULE-2 — The refusals that answer a client are KekropWebExceptions and are not KekropIdempotencyExceptions
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-WAIT-5, WEB-IDEMPOTENCY-FINGERPRINT-6, WEB-IDEMPOTENCY-HEADERS-5, WEB-IDEMPOTENCY-EXECUTE-8

`KekropIdempotencyException` is the failure of an application or an operator to fix (a bad configuration value, a refused argument, a table the database cannot hold). The three refusals a client meets, 409, 422 and 500 (WEB-IDEMPOTENCY-WAIT-5, WEB-IDEMPOTENCY-FINGERPRINT-6, WEB-IDEMPOTENCY-HEADERS-5), extend `KekropWebException` and do not extend it, so a caller that handles the one kind does not handle the other.

### WEB-IDEMPOTENCY-MODULE-3 — The module's names that generated route code references are a contract with the build-time handler
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-MODULE-1, WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-EXECUTE-10, WEB-HANDLER-IDEMPOTENT-3, WEB-HANDLER-IDEMPOTENT-9

The generated wrapper of an `@Idempotent` route refers by name to `KekropIdempotencyModule.store()`, the execute operation of `KekropIdempotencyStore`, `IdempotentResponse` and the three refusal exceptions (WEB-HANDLER-IDEMPOTENT-3, WEB-HANDLER-IDEMPOTENT-9). Renaming or re-typing any of them changes the generator in the same change; the handler resolves them through the classpath and never links the module, so a mismatch shows only when a route is built or run.
