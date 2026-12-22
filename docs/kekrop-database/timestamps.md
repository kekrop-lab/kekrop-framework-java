### DATABASE-TIMESTAMPS-1 — Row timestamps are opted into by two independent class-level flags
- **kind:** info

`@Table.createdAt` and `@Table.updatedAt` (both default `false`) each opt an entity into a framework-owned `created_at` or `updated_at` column, owned exactly like the implicit `id` and `version` columns. There is no Java field to annotate, because the consumer writes nothing and no setter exists. Two members rather than one switch, because an entity may want only one (an append-only log wants `createdAt` but never `updatedAt`).

### DATABASE-TIMESTAMPS-2 — created_at is stamped once at INSERT and updated_at at INSERT and before every UPDATE
- **kind:** info
- **depends:** DATABASE-TIMESTAMPS-1, DATABASE-CORE-TIMESTAMPS-1, DATABASE-CORE-TIMESTAMPS-2

`save()` always issues a full-row UPDATE, so "when the row was last written" needs no attribute-level diffing. Both stamps of one write carry the same instant, truncated to microseconds (the PostgreSQL `timestamp` resolution), so the in-memory value and the value read back compare equal rather than differing in the nanosecond tail. The running behaviour is DATABASE-CORE-TIMESTAMPS-1 and DATABASE-CORE-TIMESTAMPS-2.

### DATABASE-TIMESTAMPS-3 — Reading a timestamp whose flag is off fails fast and never returns null
- **kind:** info
- **depends:** DATABASE-TIMESTAMPS-1, DATABASE-ENTITY-5, DATABASE-HANDLER-TIMESTAMP-2

`KekropEntity.createdAt()` and `updatedAt()` never return `null` for the reason "flag off", because `null` would conflate it with "never persisted"; the handler instead generates an override that fails fast with an addressed exception naming the flag. The default in `KekropEntity` fires only on a class the build never processed (DATABASE-ENTITY-5).

### DATABASE-TIMESTAMPS-4 — The timestamp column names are reserved when the effective flag is on
- **kind:** info
- **depends:** DATABASE-TIMESTAMPS-1, DATABASE-INHERITANCE-11, DATABASE-CORE-TIMESTAMPS-4, DATABASE-HANDLER-TIMESTAMP-7

A user attribute already named `created_at` or `updated_at` fails the build once the matching effective flag is on. The reservation is enforced by `kekrop-database-handler`; at runtime core never decides that a column is a framework-owned timestamp by its name alone (DATABASE-CORE-TIMESTAMPS-4).
