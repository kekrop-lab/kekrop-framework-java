### DATABASE-POSTGRES-TYPES-1 — Each logical column type renders as one fixed PostgreSQL physical type
- **kind:** req
- **depends:** DATABASE-POSTGRES-TYPES-3, DATABASE-TYPE-1, DATABASE-TYPE-3, DATABASE-TYPE-12

The mapping applied by every column definition and by `AlterColumnLength` is `STRING` to `varchar(length)`, `TEXT` to `text`, `INT` to `integer`, `LONG` to `bigint`, `BOOL` to `boolean`, `DECIMAL` to `numeric(precision, scale)`, `DATE` to `date`, `TIMESTAMP` to `timestamptz`, `ENUM` to `varchar(length)` (DATABASE-POSTGRES-TYPES-3), `JSONB` to `jsonb`, `UUID` to `uuid` and `BYTES` to `bytea`, which takes no length: a declared `BYTES` size limit renders no DDL. The length, precision and scale come from the resolved `AttributeMeta`.

### DATABASE-POSTGRES-TYPES-2 — TIMESTAMP is timestamptz because it is a moment in time, and a zone-less timestamp is a documented trap
- **kind:** info
- **depends:** DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-7

`ColumnType.TIMESTAMP` carries an `Instant`. A zone-less `timestamp` column would silently drop the zone, so the dialect never renders it, and the reverse mapping treats a zone-less `timestamp` as unmappable (DATABASE-POSTGRES-INTROSPECT-7).

### DATABASE-POSTGRES-TYPES-3 — ENUM renders byte-for-byte like STRING, with no database enum type and no CHECK constraint
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-10

An `ENUM` column is `varchar(length)`, identical to what `STRING` renders, so adding a Java enum constant moves no DDL. This is also why introspection cannot tell the two apart: DATABASE-POSTGRES-INTROSPECT-10.
