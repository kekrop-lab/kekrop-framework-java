### DATABASE-HANDLER-EXTERNALID-1 — A hidden String field and a write accessor join an entity only while its effective externalId flag is on
- **kind:** req
- **depends:** DATABASE-HANDLER-FLAGS-1

`private String kekropExternalId` (the canonical 36-character lowercase hyphenated UUIDv7 form, not an `Instant`) and package-private `void kekropWriteExternalId(String)`, plus the shell's `writeExternalId` override delegating into it; with the flag off none exists and the `EntityAccess#writeExternalId` default no-op answers. The effective flag is the entity's own `@Table(externalId = true)` OR-ed with its donors' (DATABASE-HANDLER-FLAGS-1).

### DATABASE-HANDLER-EXTERNALID-2 — externalId() is generated for every entity and fails fast naming the class and the flag when the flag is off
- **kind:** req
- **depends:** DATABASE-HANDLER-CONTRACT-1, DATABASE-HANDLER-TIMESTAMP-2, DATABASE-EXTERNALID-3

Flag on: the accessor returns the hidden field (`null` on a fresh instance). Flag off: a `KekropDatabaseException` with the message shape of DATABASE-HANDLER-TIMESTAMP-2 for `externalId`. A hand-written `externalId()` is never overwritten.

### DATABASE-HANDLER-EXTERNALID-3 — Hydration and the generic attribute lookup answer the external_id column only when the flag is on
- **kind:** req
- **depends:** DATABASE-HANDLER-EXTERNALID-1

`kekropFromRow` reads `kekropExternalId` off the `external_id` column through `JdbcValues.string` (a present `NULL`, for a row written before the column existed, hydrates a `null` String and never fails fast); `kekropAttributeValue("external_id")` answers with the field's value.

### DATABASE-HANDLER-EXTERNALID-4 — The baked external_id attribute is a fixed-length 36 NOT NULL STRING with the externalIdColumn marker
- **kind:** req
- **depends:** DATABASE-HANDLER-EXTERNALID-1

The attribute is `STRING` with length 36 and not the 255 default of `STRING`, `notNull` true, and `externalIdColumn` true, mutually exclusive with `createdAtColumn` and `updatedAtColumn`. It is appended after `created_at` and `updated_at`, and only when the flag is on.

### DATABASE-HANDLER-EXTERNALID-5 — The baked index list carries the framework-owned unique external_id index last when the flag is on
- **kind:** req
- **depends:** DATABASE-HANDLER-EXTERNALID-4

`new IndexMeta(List.of("external_id"), true, "")` is appended after the deduplicated donor and own indexes and is never a candidate for the `@Index` dedup: `external_id` is a reserved column name that a user `@Index` can never legally name while the flag is on. With the flag off the index list is unchanged.

### DATABASE-HANDLER-EXTERNALID-6 — An attribute named external_id is a build error only while the effective flag is on
- **kind:** req
- **depends:** DATABASE-HANDLER-TIMESTAMP-7

Same shape, wording and origin-dependent attribution as DATABASE-HANDLER-TIMESTAMP-7, through the one shared function `checkReservedTimestampName` (kept as one function rather than a third copy, despite its name). A donor-contributed `external_id` is rejected against the subject entity's flag, and with the flag off the name is legal.
