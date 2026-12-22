### DATABASE-CORE-VALUES-1 — JdbcValues readers read a column by name and return null for a present NULL column
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-7

The generated entity hydration reads each column by name through the `JdbcValues` readers for strings (`STRING`, `TEXT` and `JSONB`; the string reader also reads a column whose JDBC type is `OTHER` through `getString`, because PgJDBC returns a `PGobject` for `jsonb`), integers, longs, booleans, decimals and `java.util.UUID` values (`UUID`), so the column order of a result set never matters. A present-but-`NULL` column yields `null`, never a fail-fast.

### DATABASE-CORE-VALUES-2 — A value of the wrong runtime type fails with an addressed exception and no numeric widening
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-1, DATABASE-CORE-RAW-10

Reading a value of the wrong runtime type fails with an addressed exception, and there is no numeric widening: an `Integer` is never promoted to the `Long` that `longValue` asked for. The one exception is the string reader reading an `OTHER` column (DATABASE-CORE-VALUES-1); every other column keeps this rule. These are the same rules as `KekropRow` (DATABASE-CORE-RAW-10).

### DATABASE-CORE-VALUES-3 — instant and date additionally accept the JDBC 4.3 driver-native shapes
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-2

`instant` accepts an `Instant` as-is, a `Timestamp` or an `OffsetDateTime` (converted with `toInstant()`); `date` accepts a `LocalDate` as-is or a `java.sql.Date` (`toLocalDate()`). Any other actual type is the addressed type-mismatch exception. Per JDBC 4.3 §B.3 an untyped `getObject(label)` of a `TIMESTAMP` or `DATE` column returns a driver-native shape, never `Instant` or `LocalDate` directly.

### DATABASE-CORE-VALUES-4 — A missing column is not wrapped and surfaces as the driver's SQLException
- **kind:** info
- **depends:** DATABASE-CORE-VALUES-1

Unlike `KekropRow` there is no "absent column" addressed wrapping: every reader declares `throws SQLException`, propagated verbatim, matching the fixed `EntityAccess.fromRow` contract. Generated bodies stay dumb; this class owns every type-mapping decision.

### DATABASE-CORE-VALUES-5 — enumValue resolves the stored name against the enum class and fails on an unknown value
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-1, DATABASE-TYPE-12

`enumValue` resolves a stored enum name against the enum class; a present `NULL` returns `null`. A stored value matching none of the declared constants fails with an addressed exception naming the column, the value and the known constants; `null` is deliberately never substituted, since it would be indistinguishable from a genuine `NULL` column.

### DATABASE-CORE-VALUES-6 — enumValue is the per-row last line of defence behind the startup scan
- **kind:** info
- **depends:** DATABASE-CORE-VALUES-5, DATABASE-CORE-ENUMCHECK-3

The per-row check turns stored data corruption into a loud failure rather than a silent logic error downstream; the startup validation (DATABASE-CORE-ENUMCHECK-3) is the first line.

### DATABASE-CORE-VALUES-7 — JdbcValues and GeneratedSupport are the core-side runtime support of the generated mapping glue
- **kind:** info
- **depends:** DATABASE-HANDLER-SHELL-1, DATABASE-HANDLER-SUPPORT-1, DATABASE-HANDLER-REGISTRAR-1

`JdbcValues` is the hand-written reader of the Java-type mapping that a generated `kekropFromRow` calls; the generated member shapes, the `EntityAccess` shell and the registrar design are described in DATABASE-HANDLER-SHELL-1, DATABASE-HANDLER-SUPPORT-1 and DATABASE-HANDLER-REGISTRAR-1. Generated bodies stay dumb: a plain sequence of assignments calling these helpers. Both classes are public because a handler-generated class in the entity's own package calls them across packages.

### DATABASE-CORE-VALUES-9 — stringEquals, listOf and mapOf behave as the JDK calls they stand for
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-7

`stringEquals(a, b)` is `a.equals(b)`; `listOf(Object[])` is a fixed-size `Arrays.asList` view that accepts a more specific array type; `mapOf(keys, values)` builds an insertion-ordered map from two parallel arrays (a `Map` literal has no AST node, so the generated registrar emits two arrays) and throws `KekropDatabaseException` when their lengths differ, a generated-registrar defect.

### DATABASE-CORE-VALUES-10 — The bytes reader returns the column's array as read, null for a present NULL, and fails on a value of another type
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-2, DATABASE-TYPE-21, DATABASE-TYPE-23

`JdbcValues` reads a `BYTES` column by name and returns the `byte[]` the driver delivered without copying it (DATABASE-TYPE-23); a present `NULL` yields `null` and an empty value yields an empty array, never `null`. Any other actual type is the addressed type-mismatch exception of DATABASE-CORE-VALUES-2.

### DATABASE-CORE-VALUES-11 — copyBytes returns a new array of equal content, and null for null
- **kind:** req
- **depends:** DATABASE-CORE-VALUES-7, DATABASE-HANDLER-SNAPSHOT-11

`JdbcValues.copyBytes` is the null-safe copy the generated snapshot copy assigns for a `BYTES` attribute (DATABASE-HANDLER-SNAPSHOT-11): a non-null array yields a new array of the same content, so changing either array never changes the other, and an empty array yields a new empty array; `null` yields `null`. It is public because a handler-generated class calls it across packages (DATABASE-CORE-VALUES-7).
