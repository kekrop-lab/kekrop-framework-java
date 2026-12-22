### WEB-IDEMPOTENCY-CONFIG-1 — The module reads three keys at the prefix web-idempotency: database-name, wait-timeout-seconds and cleanup-interval-minutes
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1, LIFECYCLE-CONFIG-7

The keys are read from the shared config source (LIFECYCLE-CONFIG-1) at the prefix `web-idempotency`, so `web-idempotency.wait-timeout-seconds` in the file and `WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS` in the environment (LIFECYCLE-CONFIG-7). `database-name` is the name of the `KekropDatabase` the store uses and is absent by default, which selects the default database. `wait-timeout-seconds` is the concurrent-wait bound and defaults to `10`. `cleanup-interval-minutes` is the cleanup period and defaults to `60`.

### WEB-IDEMPOTENCY-CONFIG-2 — A non-integer or non-positive timeout or interval, or a blank database name, fails at startup naming the key
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-CONFIG-1

A `wait-timeout-seconds` value that is not an integer or is outside `1` to `2147483`, a `cleanup-interval-minutes` value that is not an integer or is below 1, and a `database-name` that is present but blank, is a configuration error that fails startup with an exception naming the key and the raw value. A bad value is never replaced by the default. The upper bound of the timeout keeps its milliseconds within the integer range of the PostgreSQL `lock_timeout`.

### WEB-IDEMPOTENCY-CONFIG-3 — The module declares its three keys in a config-key descriptor whose defaults equal the documented defaults
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-CONFIG-1, LIFECYCLE-DESCRIPTOR-1

`META-INF/kekrop/config-descriptor.properties` declares exactly the keys of WEB-IDEMPOTENCY-CONFIG-1, each with a non-blank type and description and `secret=false`. The defaults are `10` and `60`; `database-name` declares a blank default.
