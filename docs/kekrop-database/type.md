### DATABASE-TYPE-1 — ColumnType is a closed set of exactly twelve logical types
- **kind:** req

`ColumnType` declares exactly `STRING`, `TEXT`, `INT`, `LONG`, `BOOL`, `DECIMAL`, `TIMESTAMP`, `DATE`, `ENUM`, `JSONB`, `UUID` and `BYTES`. Annotations speak only these logical types, never a raw SQL or DDL fragment; there is no `columnDefinition`-style escape hatch (use the raw lane or `MANUAL` schema).

### DATABASE-TYPE-2 — A foreign key is an attribute property and not a logical type
- **kind:** info
- **depends:** DATABASE-TYPE-1

A foreign-key reference is an attribute property (`@Attribute.references`), not a member of this set. Type parameters are separate annotation members (`length`, `precision`, `scale`), because an annotation value cannot itself carry a parameterized type.

### DATABASE-TYPE-3 — Each type carries one parameter kind: NONE, LENGTH or PRECISION_SCALE
- **kind:** req
- **depends:** DATABASE-TYPE-1

`parameterKind()` is `LENGTH` for `STRING`, `ENUM` and `BYTES`, `PRECISION_SCALE` for `DECIMAL` and `NONE` for every other type. `supportsLength()` and `supportsPrecisionScale()` report exactly that. The contract lives on the enum itself, never in a companion lookup table.

### DATABASE-TYPE-4 — The framework defaults are length 255 for STRING and ENUM, no limit for BYTES and precision 19, scale 4 for DECIMAL
- **kind:** req
- **depends:** DATABASE-TYPE-3, DATABASE-TYPE-22

`defaultLength()` is 255 for `STRING` and `ENUM` and `-1` (no limit, DATABASE-TYPE-22) for `BYTES`; `defaultPrecision()` is 19 and `defaultScale()` is 4 for `DECIMAL`. These are the framework's own defaults, never the database's.

### DATABASE-TYPE-5 — A default of a parameter the type does not accept is a KekropDatabaseException
- **kind:** req
- **depends:** DATABASE-TYPE-3

`defaultLength()` on a type whose `supportsLength()` is false, and `defaultPrecision()` or `defaultScale()` on a type whose `supportsPrecisionScale()` is false, throw `KekropDatabaseException` naming the constant and its parameter kind. They never return the `-1` sentinel.

### DATABASE-TYPE-6 — Each type maps to a fixed list of standard Java types and accepts exactly those
- **kind:** req
- **depends:** DATABASE-TYPE-1

`javaTypes()` is `STRING`, `TEXT`: `String`; `INT`: `int`, `Integer`; `LONG`: `long`, `Long`; `BOOL`: `boolean`, `Boolean`; `DECIMAL`: `BigDecimal`; `TIMESTAMP`: `Instant`; `DATE`: `LocalDate`; `JSONB`: `String`; `UUID`: `java.util.UUID`; `BYTES`: `byte[]`. `accepts(Class)` is true exactly for those, and the returned list is immutable and in declared order. There are no custom framework value types.

### DATABASE-TYPE-7 — ENUM accepts any type that is or extends Enum, including a constant-specific class body
- **kind:** req
- **depends:** DATABASE-TYPE-6

`ENUM.accepts(javaType)` is `Enum.class.isAssignableFrom(javaType)`, deliberately not `Class#isEnum()`, which is false for the compiler-synthesized subclass of a constant with its own class body. A non-enum type is rejected.

### DATABASE-TYPE-8 — ENUM.javaTypes() is an empty list because its accepted set is open
- **kind:** req
- **depends:** DATABASE-TYPE-7

The accepted Java types of `ENUM` cannot be enumerated, so `javaTypes()` returns an empty list rather than a misleading fixed one. It is the sole exception to the otherwise strict one-to-one correspondence; callers test a candidate with `accepts(Class)`.

### DATABASE-TYPE-10 — Entity fields use wrapper types only and nullability is governed by notNull alone
- **kind:** info
- **depends:** DATABASE-TYPE-6, DATABASE-CORE-CRUD-8, DATABASE-HANDLER-VALIDATION-1

A primitive entity field is a build error, enforced by `kekrop-database-handler`. `ColumnType.javaTypes()` itself still lists the primitive variants for `INT`, `LONG` and `BOOL`. Because the field is always a reference type, a nullable column always has a representable `null`; a `null` in a `notNull` attribute surfaces at save time (DATABASE-CORE-CRUD-8), the accepted price of uniformity.

### DATABASE-TYPE-11 — TIMESTAMP is a moment in time and has no zone-less variant
- **kind:** info
- **depends:** DATABASE-TYPE-6

`TIMESTAMP` maps to `java.time.Instant`; there is no zone-less wall-clock variant. The physical storage (for example PostgreSQL `timestamptz`) is the dialect's concern, not the logical type's.

### DATABASE-TYPE-12 — ENUM is stored as varchar byte-for-byte like STRING, by the constant's name
- **kind:** info
- **depends:** DATABASE-TYPE-7, DATABASE-HANDLER-ENUM-3

An `ENUM` attribute is stored as `varchar(length)`, so adding a Java enum constant moves no DDL; storage is `Enum#name()`, never `ordinal()`. There is no `enumClass` annotation member: the enum class comes from the field's declared type, while `length` stays explicit with a build-time check in `kekrop-database-handler` that every constant fits it. `KekropCondition` takes an enum value directly and core converts it at bind time.

### DATABASE-TYPE-13 — A field/type mismatch or an inapplicable type parameter fails the build, addressed and complete
- **kind:** info
- **depends:** DATABASE-TYPE-3, DATABASE-TYPE-6, DATABASE-TYPE-18, DATABASE-HANDLER-VALIDATION-5, DATABASE-HANDLER-VALIDATION-18, DATABASE-HANDLER-REPORTING-1

The contract is fixed here and coded in `kekrop-database-handler`: a parameter the type does not accept (for example `length` on `INT` or on `UUID`), a `JSONB` attribute on a field that is not a `String` (DATABASE-HANDLER-VALIDATION-18), or a `UUID` mismatch between field and type (DATABASE-TYPE-18), fails the build, never silently ignored and never deferred to runtime. Reporting is addressed (class, field, reason, what was expected) and complete (every entity and attribute swept, every violation reported in one pass, no fix-one-discover-next loop).

### DATABASE-TYPE-14 — Every entity has a surrogate LONG id and every foreign key is a LONG onto an id
- **kind:** info

Id policy: the surrogate id is always logical `LONG`, generated database-side through a sequence (PostgreSQL: identity column), and every foreign-key reference is `LONG` onto an id. There is no `@PK` and no natural key; natural-key uniqueness goes through a unique index. The id marking mechanics belong to the annotation and contract-interface surface, not to this enum.

### DATABASE-TYPE-15 — JSONB holds a JSON document as a Java String and the framework takes no JSON library dependency
- **kind:** req
- **depends:** DATABASE-TYPE-1, DATABASE-TYPE-3, DATABASE-TYPE-6

`JSONB` has parameter kind `NONE` and `accepts(Class)` is true for `String` alone; a JSON tree, `Map` or any other object type is not accepted. The database feature never parses, builds or depends on a JSON library: the application owns the document text.

### DATABASE-TYPE-16 — A JSONB value is written and read whole as a String, and Java null is SQL NULL while the JSON literal null is a value
- **kind:** req
- **depends:** DATABASE-TYPE-15

Save writes the whole value and load returns it as a `String`. A Java `null` is SQL `NULL`; the JSON literal `null` (the string `"null"`) is an ordinary non-null value that is stored and read back as such.

### DATABASE-TYPE-17 — A jsonb value read back may differ from the written text while being the same JSON value
- **kind:** info
- **depends:** DATABASE-TYPE-15

PostgreSQL normalizes a stored `jsonb` value (whitespace, key order, duplicate keys), so the `String` read back may differ character by character from the one written. The framework does not compensate; callers compare JSON values, not texts.

### DATABASE-TYPE-18 — A UUID attribute requires a java.util.UUID field and a java.util.UUID field requires the UUID type
- **kind:** req
- **depends:** DATABASE-TYPE-1, DATABASE-TYPE-3, DATABASE-TYPE-6, DATABASE-TYPE-13

`UUID` has parameter kind `NONE` and `accepts(Class)` is true for `java.util.UUID` alone. An `@Attribute` whose logical type is `UUID` on a field of any other Java type, an `@Attribute` on a `java.util.UUID` field whose logical type is not `UUID`, and a `length`, `precision` or `scale` on a `UUID` attribute each fail the build by the reporting rules of DATABASE-TYPE-13. The rule holds for a `@Table` entity and for a `@TableSuperclass` donor alike.

### DATABASE-TYPE-19 — A UUID value travels as java.util.UUID end to end and the framework never parses or renders it as text
- **kind:** req
- **depends:** DATABASE-TYPE-18

A `UUID` attribute is stored as the database's native uuid type, saved and loaded as the `java.util.UUID` object itself, and a Java `null` is SQL `NULL` on a nullable attribute; `notNull` behaves as for every other type. A `String` is never accepted in its place and no UUID text form is parsed or produced by the framework.

### DATABASE-TYPE-20 — A new logical type is a new constant, and every switch over ColumnType is exhaustive without a default
- **kind:** info
- **depends:** DATABASE-TYPE-1

`ColumnType` grows only by adding a constant, never by repurposing one, so existing attribute declarations keep their meaning. The switches over `ColumnType` in the framework (the `java.sql.Types` hint and the bindable-value mapping of `kekrop-database-core`, the physical type and the array element type of `kekrop-database-postgres`, the hydration reader and Java type of `kekrop-database-handler`) have no `default` branch, so a new constant is a compile error until every one of them handles it. A code base outside the framework that switches exhaustively over `ColumnType` stops compiling the same way when it moves to a version with a new constant.

### DATABASE-TYPE-21 — BYTES holds a byte[] as an opaque whole value, and null and an empty array are distinct values that round-trip unchanged
- **kind:** req
- **depends:** DATABASE-TYPE-1, DATABASE-TYPE-3, DATABASE-TYPE-6, DATABASE-TYPE-22

`BYTES` has parameter kind `LENGTH` (DATABASE-TYPE-22) and `accepts(Class)` is true for `byte[]` alone. The value is written and read whole: no streaming, no large object and no partial read. A Java `null` is SQL `NULL` on a nullable attribute, an empty array is a stored non-null empty value, and each is read back as written; `notNull` behaves as for every other type, so an empty array satisfies it and `null` does not.

### DATABASE-TYPE-22 — Attribute.length on a BYTES attribute is the optional maximum size in bytes, and -1 means no limit
- **kind:** req
- **depends:** DATABASE-TYPE-21, DATABASE-TYPE-3, DATABASE-CORE-CRUD-20, DATABASE-HANDLER-VALIDATION-22

A `BYTES` attribute may declare `length` as the largest accepted value size in bytes; the unspecified value `-1` declares no limit, and a `BYTES` attribute that declares none has none. The limit is a framework check, not a column property: it renders no DDL, so it is no part of the schema reconciliation, and the check and its failure are DATABASE-CORE-CRUD-20. A `length` of `0` or below `-1` is a build error (DATABASE-HANDLER-VALIDATION-22).

### DATABASE-TYPE-23 — A BYTES value is held by reference: the entity keeps the caller's array and no copy is made on set, get, insert or read
- **kind:** req
- **depends:** DATABASE-TYPE-21, DATABASE-HANDLER-SNAPSHOT-11, DATABASE-CORE-HOOKS-9

The entity field holds the array it was given, and the generated hydration assigns the array it read straight into the field. The framework copies a `BYTES` value in exactly one place, the `@BeforeUpdate` snapshot (DATABASE-HANDLER-SNAPSHOT-11); change detection compares by content (DATABASE-CORE-HOOKS-9).

### DATABASE-TYPE-24 — A BYTES value cannot be an index key, a unique key, a sort key, a filter operand or a foreign key
- **kind:** info
- **depends:** DATABASE-TYPE-21, DATABASE-HANDLER-INDEXES-19, DATABASE-HANDLER-VALIDATION-22, DATABASE-QUERY-26, DATABASE-CORE-WHERE-22

A binary blob has no meaningful order and no use as a key, so the system refuses each use: an `@Index` (plain or unique) and `references` at build time (DATABASE-HANDLER-INDEXES-19, DATABASE-HANDLER-VALIDATION-22), `sortedBy` and a condition at the call, before any SQL (DATABASE-QUERY-26, DATABASE-CORE-WHERE-22). An upsert `onConflict` needs a unique index, so it is closed to a `BYTES` attribute through the same build-time refusal.

### DATABASE-TYPE-25 — BYTES reuses the LENGTH parameter kind as a byte count and is the only LENGTH type whose default is no limit
- **kind:** info
- **depends:** DATABASE-TYPE-22

`BYTES` takes its size limit through the same `length` parameter as `STRING` and `ENUM`, so its parameter kind is `LENGTH`, but there the value counts bytes, not characters. Its default is `-1`, meaning no limit, where `STRING` and `ENUM` default to `255`; no other `LENGTH` type defaults to no limit.
