### DATABASE-HANDLER-HYDRATION-1 — A valid entity gets a private kekropId field and package-private kekropFromRow, kekropAttributeValue and kekropWriteId members on itself
- **kind:** req
- **depends:** DATABASE-HANDLER-VERSION-1, DATABASE-HANDLER-TIMESTAMP-1

Added through `Context.editClass()` only on zero violations: `private Long kekropId` (the backing field of the framework-owned surrogate id), `static <Entity> kekropFromRow(ResultSet row) throws SQLException`, `Object kekropAttributeValue(String attributeName)` and `void kekropWriteId(long id)`. The three methods are package-private (`AccessLevel.PACKAGE_PRIVATE`): reachable from the same-package shell, not part of the entity's public API. The version and flag members are in DATABASE-HANDLER-VERSION-1 and DATABASE-HANDLER-TIMESTAMP-1.

### DATABASE-HANDLER-HYDRATION-2 — kekropFromRow allocates through the no-arg constructor, assigns each attribute from the row by logical name, then the id
- **kind:** req
- **depends:** DATABASE-HANDLER-HYDRATION-1, DATABASE-HANDLER-VALIDATION-11

The instance is created through the entity's own no-arg constructor (guaranteed to exist by DATABASE-HANDLER-VALIDATION-11); each `@Attribute` field is assigned from `row` by the `JdbcValues` reader addressed by the attribute's logical (column) name, never the Java field's own name; then `kekropId` is read with `JdbcValues.longValue(row, "id")` and the instance returned. An entity with no attributes still hydrates its id, and all-`NULL` attribute values materialize as `null`. A Unicode field name round-trips.

### DATABASE-HANDLER-HYDRATION-3 — The JdbcValues reader is chosen by the attribute's logical type
- **kind:** req
- **depends:** DATABASE-HANDLER-HYDRATION-2, DATABASE-HANDLER-ENUM-7, DATABASE-CORE-VALUES-10

`STRING`, `TEXT` and `JSONB` use `string`, `INT` uses `integer`, `UUID` uses `uuid`, `BYTES` uses `bytes` (DATABASE-CORE-VALUES-10), `LONG` uses `longValue`, `BOOL` uses `booleanValue`, `DECIMAL` uses `decimal`, `TIMESTAMP` uses `instant`, `DATE` uses `date`, and `ENUM` uses `enumValue` with a class argument (DATABASE-HANDLER-ENUM-7). The selection is exhaustive switches over `ColumnType` with no default, so a new logical type without a mapping is a compile error.

### DATABASE-HANDLER-HYDRATION-4 — The reader's return type is assigned into the field with no defensive cast
- **kind:** info
- **depends:** DATABASE-HANDLER-VALIDATION-17

The reader and its declared return type come from the logical type, not from the Java field type; see DATABASE-HANDLER-VALIDATION-17 for the consequence of a mismatching field.

### DATABASE-HANDLER-HYDRATION-5 — kekropAttributeValue answers each attribute by logical name and ends in a throw or a call to the donor
- **kind:** req
- **depends:** DATABASE-HANDLER-HYDRATION-1

The body is one `if (GeneratedSupport.stringEquals(attributeName, "<logical name>")) return this.<field>;` per attribute (no `else`, each arm returns), then the version arm and the `created_at`, `updated_at` and `external_id` arms when their flags are set, then either `return super.kekropAttributeValue(attributeName);` (an entity with a donor superclass) or a `KekropDatabaseException` `Unknown attribute requested from the generated kekropAttributeValue on <qName>`. The throw is unreachable through the framework's own callers, which pass only names from this entity's `TableMeta`.

### DATABASE-HANDLER-HYDRATION-6 — kekropWriteId stores the id as a boxed Long and the generated id() reads it back
- **kind:** req
- **depends:** DATABASE-HANDLER-HYDRATION-1, BYTECODE-OPERATORS-3

The statement is `this.kekropId = (Long) id`, a primitive-to-reference cast that `kekrop-bytecode` lowers to `Long.valueOf` (BYTECODE-OPERATORS-3). A fresh instance reports `null` and, after `kekropWriteId(n)`, `n`.
