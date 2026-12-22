### DATABASE-CORE-TRANSACTION-1 — TransactionContext is the one execution point and defaults to auto-commit per operation
- **kind:** info

There is one per open `KekropDatabase`. `withConnection(ConnectionCallback)` is the single internal point every generated persistence method and the raw lane route through, so one generated `save()` or `delete()` is one atomic, immediately committed action with no ceremony for the typical single-action path.

### DATABASE-CORE-TRANSACTION-2 — withConnection outside a transaction borrows a fresh auto-commit connection and always releases it
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-1

With no transaction bound to the calling thread it borrows a connection, runs the callback once and closes it. A connection borrowed with auto-commit off (a common pool configuration, such as HikariCP) is switched to auto-commit for the call and restored to off before return, because otherwise every non-transactional write would run in an implicit transaction that is never committed.

### DATABASE-CORE-TRANSACTION-3 — A failure inside withConnection is wrapped in KekropDatabaseException and the connection is released
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-2

A `SQLException` from the callback becomes `KekropDatabaseException("Database operation failed.")` with the cause; a failure to obtain, read or switch the connection is likewise an addressed `KekropDatabaseException`.

### DATABASE-CORE-TRANSACTION-4 — transaction groups the calls of its callback on one manual-commit connection
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-1

`transaction(...)` groups every database call the callback makes on the calling thread into one transaction: they share one connection with auto-commit off, a normal return commits and returns the callback's result.

### DATABASE-CORE-TRANSACTION-5 — Any Throwable rolls the transaction back and is rethrown unchanged
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4

Including a checked exception smuggled through `Supplier.get()` by a sneaky throw: the same instance is rethrown and the connection is rolled back and released, not abandoned with an open transaction. If the rollback itself fails the connection is discarded and the original exception, not the secondary failure, reaches the caller.

### DATABASE-CORE-TRANSACTION-6 — A nested transaction call on the same thread fails fast unless the outer one is joinable
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4, DATABASE-CORE-TRANSACTION-12, DATABASE-CORE-TRANSACTION-13

A transaction call made while one is already bound to the same thread is accepted exactly when the bound transaction is joinable, whichever of the two calls (`transaction(...)` or `joinableTransaction(...)`) it is, and then it joins it (DATABASE-CORE-TRANSACTION-13). Inside an ordinary transaction both nested calls are refused.

### DATABASE-CORE-TRANSACTION-7 — The connection's original auto-commit value is restored after commit and rollback
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4

After commit or rollback the connection keeps the auto-commit mode it had when borrowed, never a hard-coded `true`, so a pool that does not reset connection state on `close()` does not hand the next borrower a mode it never asked for.

### DATABASE-CORE-TRANSACTION-8 — A connection whose commit, rollback or auto-commit restoration fails is aborted and never pooled
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4

A connection whose commit, rollback or auto-commit restoration fails is discarded and never returned to the pool, so a corrupted connection never reaches a later borrower; a failed commit surfaces as a `KekropDatabaseException`.

### DATABASE-CORE-TRANSACTION-10 — A transaction is thread-bound, not propagated, and only a joinable one can be joined
- **kind:** info
- **depends:** DATABASE-CORE-TRANSACTION-6, DATABASE-CORE-TRANSACTION-13

A plain `ThreadLocal`: a transaction never crosses threads. A nested `transaction(...)` or `joinableTransaction(...)` call joins the existing transaction only when that one is joinable (DATABASE-CORE-TRANSACTION-13); against an ordinary transaction it fails fast (DATABASE-CORE-TRANSACTION-6).

### DATABASE-CORE-TRANSACTION-11 — There is no manual begin, commit or rollback, no savepoints, isolation levels or read-only hints
- **kind:** info

The callback shape covers lexical-scope grouping and structurally cannot leak an open transaction into the pool. The transaction API offers no manual begin, commit or rollback, no savepoints, no isolation levels and no read-only hints.

### DATABASE-CORE-TRANSACTION-12 — joinableTransaction opens a transaction that nested calls of either kind can join
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4, DATABASE-CORE-TRANSACTION-5, DATABASE-CORE-TRANSACTION-13

`KekropDatabase.joinableTransaction(Supplier)` and `joinableTransaction(Runnable)`, next to the `transaction(...)` overloads, open a transaction that behaves as `transaction(...)` does (DATABASE-CORE-TRANSACTION-4, DATABASE-CORE-TRANSACTION-5: one manual-commit connection, commit on normal return, rollback and unchanged rethrow of any `Throwable`) and additionally can be joined by a nested `transaction(...)` or `joinableTransaction(...)` (DATABASE-CORE-TRANSACTION-13). Called inside an already bound joinable transaction, it does not open a new one: it joins that one.

### DATABASE-CORE-TRANSACTION-13 — A transaction call nested in a joinable transaction joins it flat, whichever call it is
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4, DATABASE-CORE-TRANSACTION-6, DATABASE-CORE-TRANSACTION-11, DATABASE-CORE-TRANSACTION-12

A `transaction(...)` or `joinableTransaction(...)` call made on the same thread and on the same `KekropDatabase` inside a joinable transaction joins it, at any nesting depth, and always the outermost transaction: its work runs on the outer connection, its normal completion commits nothing and returns the callback's result, and only the outer transaction commits or rolls back. The join is flat: there is no savepoint (DATABASE-CORE-TRANSACTION-11), so the nested call cannot be rolled back on its own. A nested call joins exactly when the outer transaction is joinable (DATABASE-CORE-TRANSACTION-6).

### DATABASE-CORE-TRANSACTION-14 — A Throwable escaping a joined transaction makes the outer transaction roll back
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-5, DATABASE-CORE-TRANSACTION-13

A `Throwable` escaping a joined `transaction(...)` or a joined `joinableTransaction(...)` is rethrown unchanged to its caller and marks the outer transaction rollback-only. The outer transaction then rolls back even when the caller caught and swallowed that exception, and its completion throws a `KekropDatabaseException` stating that a joined transaction failed, instead of committing a half-done unit of work.

### DATABASE-CORE-TRANSACTION-15 — Another KekropDatabase is never joined
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-13

A call on a different `KekropDatabase` (another named database) made inside a joinable transaction is not part of it: it behaves as it does outside any transaction, or as its own transaction on its own connection, and is committed or rolled back independently of the outer transaction. The joinable guarantee covers exactly one `KekropDatabase`.

### DATABASE-CORE-TRANSACTION-16 — isTransactionBound reports whether a transaction of this KekropDatabase is bound to the calling thread
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4, DATABASE-CORE-TRANSACTION-12, DATABASE-CORE-TRANSACTION-15

`KekropDatabase.isTransactionBound()` returns `true` exactly when a transaction of this `KekropDatabase`, ordinary or joinable, is bound to the calling thread, and `false` otherwise, including when only a transaction of another `KekropDatabase` is bound (DATABASE-CORE-TRANSACTION-15). It is read-only: it never opens, joins or alters a transaction.
