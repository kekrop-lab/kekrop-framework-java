### WEB-E2E-IDEMPOTENT-1 — The idempotent-app sandbox runs against a real PostgreSQL named by the KEKROP_IT variables, else a container the testkit starts
- **kind:** info
- **depends:** DATABASE-TESTKIT-MODES-1, DATABASE-TESTKIT-MODES-3

The sandbox's suites use the `kekrop-database-testkit` fixture configured with the three variable names `KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and `KEKROP_IT_DB_PASSWORD`. When they name a database it is used; when they are unset and Testcontainers is on the sandbox's test classpath the testkit starts a PostgreSQL container (DATABASE-TESTKIT-MODES-1); when neither serves, the run fails and never skips (DATABASE-TESTKIT-MODES-3). The variables of the invoking process reach the sandbox build by being inherited by the forked invoker build. It is the one sandbox of the rig that needs an external service.

### WEB-E2E-IDEMPOTENT-2 — The idempotent-app sandbox proves the @Idempotent routes through the generated dispatchers, a started server and the real idempotency module
- **kind:** info
- **depends:** WEB-E2E-IDEMPOTENT-1, WEB-E2E-TESTING-4, WEB-HANDLER-IDEMPOTENT-16, WEB-IDEMPOTENCY-FINGERPRINT-9

The sandbox is a sample application whose controller routes carry `@Idempotent`, woven at `process-classes` by the real `kekrop-maven-plugin` with `kekrop-web-handler` and `kekrop-database-handler`. Its `*IT` suites run under `maven-failsafe-plugin`, initialise `KekropIdempotencyModule` the way the lifecycle does, start `KekropWeb` in process on an ephemeral port and call it over real HTTP. The database is reset before each test, and the key table is read over a separate JDBC connection so a read made while a route's transaction is open checks isolation. The sandbox sets `web-idempotency.wait-timeout-seconds` to one second so that the key-in-progress answer is quick. Its routes cover both settings of `requestFingerprint` (WEB-HANDLER-IDEMPOTENT-16): with `false`, a multipart route included, a repeated key with another body replays and stores the constant marker (WEB-IDEMPOTENCY-FINGERPRINT-9); with the default it answers `422`.

### WEB-E2E-IDEMPOTENT-3 — A retried @Put @Idempotent route with a stale If-Match gets the replayed success, and a new key with the same stale tag gets 412
- **kind:** req
- **depends:** WEB-E2E-IDEMPOTENT-2, WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-9, WEB-RESPONSE-20

The sandbox has a `@Put @Idempotent` route whose body compares `If-Match` with the current tag by `EntityTags.matchesStrong` (WEB-RESPONSE-20) and, on a match, saves and changes the tag. A first call with key K, a body and `If-Match` of the tag t1 succeeds. A retry with the same K, the same body and the same, now stale, t1 is answered with the stored success and the `Idempotent-Replayed` header, and the route body does not run again, so the tag is bumped once. A call with a new key and the stale t1 runs the route and is answered `412`.
