### DATABASE-HANDLER-VERSION-1 — Every entity gets a hidden version field, a value accessor and a write accessor, with shell overrides, unconditionally
- **kind:** req
- **depends:** DATABASE-CORE-LOCKING-2, DATABASE-CORE-LOCKING-3

No annotation: a `private Long kekropVersion` field, package-private `Long kekropVersionValue()` (returns the boxed field as-is, nullable, never unboxed) and `void kekropWriteVersion(long)` (assigns `(Long) version`), and the shell's `versionValue` and `writeVersion` overrides delegating into them. A zero-attribute entity gets the same member set.

### DATABASE-HANDLER-VERSION-2 — The version attribute is baked into TableMeta after the entity's own attributes, as a nullable LONG
- **kind:** req
- **depends:** DATABASE-HANDLER-VERSION-1, DATABASE-CORE-LOCKING-2, DATABASE-CORE-LOCKING-3

`new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, (String) null)` joins `TableMeta.attributes()` unconditionally (unlike the id, which stays out of that list by design), so schema reconciliation creates and adds the column like any other.

### DATABASE-HANDLER-VERSION-3 — The version column is nullable on every table, brand-new ones included, so reconciliation has nothing to tighten
- **kind:** info
- **depends:** DATABASE-HANDLER-VERSION-2, DATABASE-CORE-LOCKING-2, DATABASE-CORE-LOCKING-3

A `NOT NULL` column on new tables and nullable on migrated ones would leave reconciliation permanently trying to tighten the migrated ones. A `NULL` marks a pre-upgrade row never given a version by an INSERT.

### DATABASE-HANDLER-VERSION-4 — kekropFromRow reads the version off the version column and a NULL hydrates as a null Long
- **kind:** req
- **depends:** DATABASE-HANDLER-VERSION-1, DATABASE-CORE-LOCKING-2, DATABASE-CORE-LOCKING-3

The read is `JdbcValues.longValue(row, "version")`, exactly like the id; a row that existed before the upgrade hydrates a `null` and never fails fast.

### DATABASE-HANDLER-VERSION-5 — kekropAttributeValue answers the version name with the kekropVersion field as the honest fallback
- **kind:** req
- **depends:** DATABASE-HANDLER-VERSION-1, DATABASE-CORE-LOCKING-2, DATABASE-CORE-LOCKING-3

The arm `GeneratedSupport.stringEquals(attributeName, "version")` returns `this.kekropVersion` verbatim. On the version-checked write path `CrudExecutor.bindSlots` substitutes the new version (the literal `1` on INSERT, current plus one on UPDATE) and never calls it, so this arm is a fallback for any other caller of the generic attribute lane and for symmetry with every other attribute.

### DATABASE-HANDLER-VERSION-6 — The handler only supplies the door and CrudExecutor builds UPDATE ... AND version = ? and detects the conflict
- **kind:** info
- **depends:** DATABASE-POSTGRES-DML-4

The optimistic-locking logic lives in `kekrop-database-core`; the dialect renders the version predicate (DATABASE-POSTGRES-DML-4). The handler's contribution is the read and write accessors wired into the shell.
