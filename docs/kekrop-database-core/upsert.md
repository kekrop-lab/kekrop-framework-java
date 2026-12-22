### DATABASE-CORE-UPSERT-1 — An entity without a BeforeInsert or BeforeUpdate hook upserts in one statement
- **kind:** req
- **depends:** DATABASE-UPSERT-5, DATABASE-CORE-ACCESS-6, DATABASE-CORE-DIALECT-26

When the entity's access declares neither a `@BeforeInsert` nor a `@BeforeUpdate` hook (DATABASE-CORE-ACCESS-6), an `ignore()` or `replace()` upsert is one statement: `INSERT ... ON CONFLICT (<key columns>) DO NOTHING` for `ignore()`, and `INSERT ... ON CONFLICT (<key columns>) DO UPDATE SET <attribute> = EXCLUDED.<attribute>, ... RETURNING *` for `replace()`, the update setting `version` and `updated_at` as DATABASE-UPSERT-5 requires.

### DATABASE-CORE-UPSERT-2 — An entity with a BeforeInsert or BeforeUpdate hook locks the existing row by key before it writes
- **kind:** req
- **depends:** DATABASE-UPSERT-6, DATABASE-UPSERT-9, DATABASE-CORE-ACCESS-6, DATABASE-CORE-DIALECT-26

When the entity's access declares either hook (or does not say, DATABASE-CORE-ACCESS-6), the call first locks the existing row by key (`SELECT ... FOR UPDATE`), then takes the update path, or the insert path with `INSERT ... ON CONFLICT DO NOTHING`. When that INSERT loses a race, the call retries on the update path, bounded as DATABASE-UPSERT-9 requires. The hooks of DATABASE-UPSERT-6 run between the read and the write.

### DATABASE-CORE-UPSERT-3 — The statement shape is an internal choice behind the observable upsert behaviour
- **kind:** info
- **depends:** DATABASE-CORE-UPSERT-1, DATABASE-CORE-UPSERT-2, DATABASE-CORE-UPSERT-4, DATABASE-UPSERT-3, DATABASE-UPSERT-4, DATABASE-UPSERT-11

A caller observes only the results of DATABASE-UPSERT-3, DATABASE-UPSERT-4 and DATABASE-UPSERT-11; which shape ran is not part of the public contract. For `ignore()` and `replace()` the single statement exists so that an entity without hooks pays for one round trip, and the locked shape exists because a hook must run between the existence check and the write. `update(change)` is always the locked shape, because `change` must run on a locked row (DATABASE-CORE-UPSERT-4).

### DATABASE-CORE-UPSERT-4 — update always reads and locks the existing row by key, whatever hooks the entity declares
- **kind:** req
- **depends:** DATABASE-UPSERT-11, DATABASE-UPSERT-13, DATABASE-CORE-DIALECT-26, DATABASE-CORE-UPSERT-1, DATABASE-UPSERT-9

`update(change)` never uses the single-statement shape of DATABASE-CORE-UPSERT-1, even for an entity with no hooks. It locks the existing row by key (`SELECT ... FOR UPDATE`) and takes the existing-row path, or takes the insert path with `INSERT ... ON CONFLICT DO NOTHING`; when that INSERT loses a race the call moves to the existing-row path, bounded as DATABASE-UPSERT-9 requires. `change` runs between the lock and the UPDATE.
