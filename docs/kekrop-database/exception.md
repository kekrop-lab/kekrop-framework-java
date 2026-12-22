### DATABASE-EXCEPTION-1 — KekropDatabaseException is the unchecked base of every framework database error
- **kind:** req
- **depends:** DATABASE-ENTITY-5

`KekropDatabaseException` is the unchecked base of every framework database error and survives serialization. The same exception is thrown for an entity class the build never processed (DATABASE-ENTITY-5).

### DATABASE-EXCEPTION-2 — The database api declares no checked exception except SchemaChange.apply
- **kind:** info
- **depends:** DATABASE-EVOLUTION-5

The database api declares no checked exception: one checked member inside an otherwise unchecked API is inconsistent and forces try/catch ceremony everywhere. `SchemaChange.apply` is the one place the api declares `throws SQLException`, because it hands the user a raw JDBC connection (DATABASE-EVOLUTION-5).

### DATABASE-EXCEPTION-3 — KekropConstraintViolationException is the unchecked subtype for a constraint violated at save time
- **kind:** req
- **depends:** DATABASE-EXCEPTION-1, DATABASE-CORE-CRUD-8, DATABASE-CORE-CRUD-20

`KekropConstraintViolationException` is the unchecked `KekropDatabaseException` subtype for a constraint violated at save time. Its triggers are a `null` in a `notNull` attribute at save time (DATABASE-CORE-CRUD-8) and a `BYTES` value longer than its declared size limit (DATABASE-CORE-CRUD-20).

### DATABASE-EXCEPTION-4 — KekropOptimisticLockException exposes the entity class and id as typed accessors
- **kind:** req
- **depends:** DATABASE-EXCEPTION-1

A conflicting write is reported as `KekropOptimisticLockException`, which carries the entity class and the id as typed accessors so a consumer can branch on it (reload and retry, or tell the user the data changed) without parsing the message. The message is in the consumer's terms, never in terms of SQL.

### DATABASE-EXCEPTION-5 — KekropRowNotFoundException is the general no-row-matched exception for a by-id write path
- **kind:** req
- **depends:** DATABASE-EXCEPTION-1, DATABASE-CORE-CRUD-5

`KekropRowNotFoundException` is the general no-row-matched exception for a by-id write path. It has the same shape as the optimistic-lock exception (typed entity class and id), is a `KekropDatabaseException` so existing catches keep working, and is the exception of a by-id DELETE that affects zero rows (DATABASE-CORE-CRUD-5).

### DATABASE-EXCEPTION-6 — The no-row exception is general and deliberately does not replace the optimistic-lock one on UPDATE
- **kind:** info
- **depends:** DATABASE-EXCEPTION-5

It is a distinct subtype rather than an error code, not delete-specific so another by-id path can reuse it. An UPDATE affecting zero rows keeps throwing `KekropOptimisticLockException`: that statement carries a version predicate, so zero rows means "changed or deleted by someone else since last sync", not a plain not-found. A DELETE by id carries no version predicate, so zero rows there is unambiguous; unifying the two would erase the distinction.
