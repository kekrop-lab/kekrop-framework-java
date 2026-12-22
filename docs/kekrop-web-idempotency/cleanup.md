### WEB-IDEMPOTENCY-CLEANUP-1 — A scheduled job deletes the rows whose keep-until has passed and no other row
- **kind:** req
- **depends:** SCHEDULER-REGISTRAR-1, WEB-IDEMPOTENCY-TABLE-5

The module contributes the job through the `KekropJobRegistrar` ServiceLoader SPI (SCHEDULER-REGISTRAR-1). Each run deletes from the table, on the store's database, every row whose keep-until has passed, in batches of 1000 rows chosen and deleted by the unique key, each batch its own statement, until a batch deletes fewer than 1000 rows. A row whose keep-until has not passed is never deleted, and the table is the only thing the job touches. A row that an open claim is replacing is skipped, never waited for, and a row whose keep-until a claim has just renewed is checked again at delete time and survives. A skipped row can make a batch come back short and end the run early; the next scheduled run deletes what is still expired.

### WEB-IDEMPOTENCY-CLEANUP-2 — The cleanup interval is the configured key cleanup-interval-minutes, hourly by default
- **kind:** req
- **depends:** WEB-IDEMPOTENCY-CLEANUP-1, WEB-IDEMPOTENCY-CONFIG-1

The job runs at the fixed rate given by `cleanup-interval-minutes` (WEB-IDEMPOTENCY-CONFIG-1), by default every 60 minutes.

### WEB-IDEMPOTENCY-CLEANUP-3 — Running the job on every node at once is harmless and an expired row not yet deleted is still treated as absent
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-CLEANUP-1, SCHEDULER-MODULE-8, WEB-IDEMPOTENCY-EXECUTE-4

Every application instance runs the job (SCHEDULER-MODULE-8) and the delete is idempotent, so no cluster-wide lock is needed. The cleanup is housekeeping only: whether an expired row is still in the table never changes what the execute operation does (WEB-IDEMPOTENCY-EXECUTE-4).

### WEB-IDEMPOTENCY-CLEANUP-4 — The cleanup job works even when the store was never opened in that JVM
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-CLEANUP-1, WEB-IDEMPOTENCY-TABLE-9

Each run opens the store itself, resolving the database at run time, and then deletes. Opening is idempotent (WEB-IDEMPOTENCY-TABLE-9), so the job needs no earlier start of the module in the same process.

### WEB-IDEMPOTENCY-CLEANUP-5 — The registrar reads its configuration through the context class loader and falls back to its own
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-CLEANUP-2, WEB-IDEMPOTENCY-CONFIG-1

The registrar runs on the thread that starts the application, whose context class loader is the one that sees the application's `kekrop.properties`. When that thread has no context class loader, the registrar uses the class loader of its own class.
