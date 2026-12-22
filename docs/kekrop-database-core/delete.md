### DATABASE-CORE-DELETE-1 — An entity whose access declares no BeforeDelete hook is deleted by one statement
- **kind:** req
- **depends:** DATABASE-QUERY-20, DATABASE-CORE-ACCESS-6, DATABASE-CORE-WHERE-15, DATABASE-POSTGRES-DML-13

When the entity's access reports `declaresBeforeDelete()` as `false` (DATABASE-CORE-ACCESS-6), the delete of every match is one `DELETE` statement with the chain's resolved predicate (DATABASE-CORE-WHERE-15): no row is read and no entity is materialized. The statement's count is the returned number.

### DATABASE-CORE-DELETE-2 — An entity with a BeforeDelete hook, or whose access does not say, is read, hooked and deleted in batches
- **kind:** req
- **depends:** DATABASE-QUERY-22, DATABASE-CORE-ACCESS-6, DATABASE-CORE-DIALECT-28

When the entity's access declares a `@BeforeDelete` hook, or does not say (DATABASE-CORE-ACCESS-6), the matching rows are read and locked a batch at a time, each batch through the locking select whose row limit is part of the statement (DATABASE-CORE-DIALECT-28), so only the batch's rows are locked. The hook runs on each materialized entity of the batch, then the batch is deleted by id, and the next batch is read until no matching row is left. The returned number is the count of rows deleted over all batches.

### DATABASE-CORE-DELETE-3 — The batched delete holds no more than one batch of entities at a time
- **kind:** req
- **depends:** DATABASE-CORE-DELETE-2

The batched delete drops its references to a batch's entities before it reads the next batch, so its memory use is bounded by the batch size and not by the number of matching rows.

### DATABASE-CORE-DELETE-4 — The delete batch size is a fixed internal constant and not part of the public contract
- **kind:** info
- **depends:** DATABASE-CORE-DELETE-2, DATABASE-CORE-DELETE-3

The batch size is not configurable and a caller cannot rely on its value; it only bounds memory (DATABASE-CORE-DELETE-3) and the number of rows locked at once.

### DATABASE-CORE-DELETE-5 — The delete of every match runs in one transaction, the caller's or one it opens itself
- **kind:** req
- **depends:** DATABASE-QUERY-23, DATABASE-CORE-HOOKS-7

The whole delete, every batch and every hook call, runs in the caller's transaction when one is bound, and otherwise in one transaction the operation opens itself and commits at the end. A hook exception or any other failure rolls that transaction back, so no row of the call stays deleted. The operation opens a transaction only when none is bound, which a single hook never does (DATABASE-CORE-HOOKS-7).
