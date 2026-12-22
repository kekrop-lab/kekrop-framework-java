### WEB-IDEMPOTENT-1 — @Idempotent is a method-level, CLASS-retained marker with a mandatory required flag, a keep duration defaulting to 24 hours and a request-fingerprint switch defaulting to on
- **kind:** req
- **depends:** WEB-STRUCTURE-4, WEB-IDEMPOTENCY-FINGERPRINT-8

`@Idempotent` targets only `METHOD`, has `RetentionPolicy.CLASS`, is not repeatable and does not carry `@KekropTrigger`: it qualifies a route that a verb annotation already declares. It declares `boolean required() default true`, so the `Idempotency-Key` header is mandatory unless a use says otherwise, and `String keep() default "PT24H"`, an ISO-8601 duration string. It also declares `boolean requestFingerprint() default true`: with `true` the request target and body of the route are compared to those of the stored record, with `false` nothing derived from them is computed or stored (WEB-IDEMPOTENCY-FINGERPRINT-8). A use that does not write the member behaves as with `true`. A route without `@Idempotent` is unchanged and pays nothing.

### WEB-IDEMPOTENT-2 — IdempotencyScope is a public interface with one method returning the scope string of a key
- **kind:** req
- **depends:** WEB-HANDLER-IDEMPOTENT-4

`IdempotencyScope` is a public interface of `kekrop-web` with the single method `String idempotencyScope()`. A type that implements it and is produced by an interceptor of the route names whose key it is (WEB-HANDLER-IDEMPOTENT-4). `kekrop-web` calls it nowhere: the generated dispatcher does, at run time, on the value the interceptor produced.

### WEB-IDEMPOTENT-3 — A route with no scope-producing interceptor shares its keys among all callers
- **kind:** info
- **depends:** WEB-IDEMPOTENT-2, WEB-IDEMPOTENCY-BOUNDARIES-3, WEB-HANDLER-IDEMPOTENT-4

Without an interceptor value implementing `IdempotencyScope` the scope is the route itself (WEB-HANDLER-IDEMPOTENT-4), so two callers who send the same key, and the same request, meet one record and the second receives the first one's response. Such a route must carry nothing sensitive in its response (WEB-IDEMPOTENCY-BOUNDARIES-3).

### WEB-IDEMPOTENT-4 — A route whose body carries a secret must turn the request fingerprint off, and a route with it off replays a repeated key whatever the body is
- **kind:** info
- **depends:** WEB-IDEMPOTENT-1, WEB-IDEMPOTENCY-FINGERPRINT-7, WEB-IDEMPOTENCY-FINGERPRINT-10, WEB-HANDLER-IDEMPOTENT-17

Write `@Idempotent(requestFingerprint = false)` on a route whose request body carries a secret such as a password: with the default, a digest of the body is stored beside the key (WEB-IDEMPOTENCY-FINGERPRINT-7), and the digest of a short or guessable secret can be tested by guessing, while with `false` nothing derived from the body is kept. The price is that the route does not notice a key reused with another body: a repeat with the same key and a different body replays the first response and is never refused with `422` (WEB-IDEMPOTENCY-FINGERPRINT-10, WEB-HANDLER-IDEMPOTENT-17), so the caller must send a new key for a new request. A route with no secret in its body keeps the default.
