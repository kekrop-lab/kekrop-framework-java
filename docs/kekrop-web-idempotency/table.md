### WEB-IDEMPOTENCY-TABLE-1 — The store is one framework-owned table named the configured table prefix plus idempotency_key
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-12, DATABASE-CORE-CONFIG-3

The physical name is the `tableNamePrefix` of the store's database configuration followed by `idempotency_key`, so with the default prefix it is `kekrop_idempotency_key`. The assembled name must match `[A-Za-z_][A-Za-z0-9_]{0,62}`; a name that does not is refused with a `KekropIdempotencyException` naming the table-name prefix, before any statement runs. The naming follows the history-table precedent (DATABASE-CORE-RUNNER-12). The table has the columns route, scope, key (type `uuid`), status, response body, response headers, request fingerprint, created-at and keep-until.

### WEB-IDEMPOTENCY-TABLE-2 — A unique index on route, scope and key makes one key record per triple
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-TABLE-1

The table has a unique index over (route, scope, key). Two committed rows never share a triple. The same key under another scope, or under another route, is another triple and another record.

### WEB-IDEMPOTENCY-TABLE-3 — The module creates the table when it is absent at startup and never alters a user table
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-TABLE-1

At startup, when the table of WEB-IDEMPOTENCY-TABLE-1 does not exist in the store's database, the module creates it with its unique index and with an index on keep-until named `<table>_keep_until_idx`, which lets the cleanup find expired rows. An existing table of that name is used as it is. The module never alters, renames or drops any other table.

### WEB-IDEMPOTENCY-TABLE-4 — Schema reconciliation neither reports nor drops the table as an orphan
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-TABLE-1, DATABASE-CORE-ORPHAN-11

A schema reconciliation of the store's database leaves the table untouched and does not list it among the orphans (DATABASE-CORE-ORPHAN-11), in both schema modes and whatever the value of `schema-drop-orphans`.

### WEB-IDEMPOTENCY-TABLE-5 — The store uses the default KekropDatabase unless the module's configuration names another one
- **kind:** req
- **depends:** DATABASE-CORE-DATABASE-4, WEB-IDEMPOTENCY-CONFIG-1, WEB-IDEMPOTENCY-TABLE-1

The claim, the response record, the table creation and the cleanup all run on one `KekropDatabase`: the default one (DATABASE-CORE-DATABASE-4) or the one named by the key `database-name` (WEB-IDEMPOTENCY-CONFIG-1). The prefix of WEB-IDEMPOTENCY-TABLE-1 is that database's own.

### WEB-IDEMPOTENCY-TABLE-6 — A key record holds the response status, body and stored headers, the request fingerprint and the keep-until instant
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-TABLE-1, WEB-IDEMPOTENCY-EXECUTE-1, WEB-IDEMPOTENCY-HEADERS-1, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-FINGERPRINT-9

Beside its route, scope and key, a record stores the response status, the response body, the response headers kept by WEB-IDEMPOTENCY-HEADERS-1, the request fingerprint of WEB-IDEMPOTENCY-FINGERPRINT-1 (the constant marker of WEB-IDEMPOTENCY-FINGERPRINT-9 when the call had none), the instant it was created and the instant until which it is kept. A row claimed but not yet completed has no response; it is visible only to its own transaction (WEB-IDEMPOTENCY-EXECUTE-1).

### WEB-IDEMPOTENCY-TABLE-7 — Of the request only the key and a digest of its target and body are stored, and no denylisted response header is
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-TABLE-6, WEB-IDEMPOTENCY-HEADERS-2, WEB-IDEMPOTENCY-FINGERPRINT-1, WEB-IDEMPOTENCY-FINGERPRINT-8

Nothing of the request is stored but the key itself and the SHA-256 digest of WEB-IDEMPOTENCY-FINGERPRINT-1 (in the form of WEB-IDEMPOTENCY-FINGERPRINT-8 not even the digest, only a constant): neither the request target, nor the request body, nor any request header other than the key is stored, because the body may hold secrets such as passwords. No response header named by the denylist of WEB-IDEMPOTENCY-HEADERS-2 is stored, `Set-Cookie` in particular.

### WEB-IDEMPOTENCY-TABLE-8 — The store is PostgreSQL-only and uses no dialect abstraction
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-TABLE-1

The claim is one `INSERT ... ON CONFLICT (route, scope, key) DO UPDATE ... WHERE keep_until <= now`, the key column has the PostgreSQL type `uuid` and the concurrent wait is bounded by a transaction-local `lock_timeout`. The store therefore works only on a PostgreSQL `KekropDatabase`; another dialect is not supported.

### WEB-IDEMPOTENCY-TABLE-9 — The table is created with CREATE TABLE IF NOT EXISTS under an advisory lock so nodes starting together do not collide
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-TABLE-3

Opening the store creates the table and the keep-until index in one transaction that first takes a PostgreSQL transaction-level advisory lock, so several application nodes starting at once serialize on it and none fails on a concurrent creation.

### WEB-IDEMPOTENCY-TABLE-10 — The logical table name is the public constant SchemaReconciler.IDEMPOTENCY_TABLE_LOGICAL_NAME, shared by the store and the reconciliation
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-TABLE-1, DATABASE-CORE-ORPHAN-11

`SchemaReconciler.IDEMPOTENCY_TABLE_LOGICAL_NAME` of `kekrop-database-core` holds `idempotency_key`. The store builds its physical name from it and the reconciliation uses it for the exclusion of DATABASE-CORE-ORPHAN-11, so the two cannot drift apart.
