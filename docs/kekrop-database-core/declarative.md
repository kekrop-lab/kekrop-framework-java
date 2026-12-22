### DATABASE-CORE-DECLARATIVE-1 — ChangeLogOperation is a sealed hierarchy kept separate from SchemaOperation
- **kind:** info

The two have different lifecycles: a `SchemaOperation` is a diff result recomputed on every `open(...)`, a `ChangeLogOperation` is an authored, immutable change-log fact applied at most once and then frozen by its entry's checksum. Core never sees SQL for either: the dialect renders it through `Dialect.changeLogDdl`, the "plan as data, dialect renders" split.

### DATABASE-CORE-DECLARATIVE-2 — ChangeLogOperation has six members whose table and column names are physical
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-1

`RenameColumn(table, from, to)`, `RenameTable(from, to)`, `DropColumn(table, column)`, `DropTable(table)`, `AddColumn(table, AttributeMeta column, Fill fill)` and `ChangeType(table, column, AttributeMeta to, String using)`; each carries its fields verbatim, is equal by value and rejects a null component. `AddColumn.column` carries the desired column's full shape, the model being the source of type and nullability.

### DATABASE-CORE-DECLARATIVE-3 — A constant fill must match the column type and random-uuid applies only to a STRING or UUID column
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-2, DATABASE-POSTGRES-CHANGELOG-9

`Fill` is sealed: `Constant(value)` and `RandomUuid()`. `AddColumn` throws `KekropDatabaseException` when a constant's Java type is not accepted by `column.type()` (the guard of `BackfillColumn`), and when `RandomUuid` is used on a column whose type is neither `STRING` nor `UUID`; the message names both accepted types. `RandomUuid` fills each existing row with its own database-generated UUIDv7: on a `STRING` column as its canonical text form, on a `UUID` column as a native `uuid` value with no text cast (DATABASE-POSTGRES-CHANGELOG-9).

### DATABASE-CORE-DECLARATIVE-4 — ChangeType requires the column to equal the target name and a non-blank using expression
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-2

`KekropDatabaseException` when `column` differs from `to.name()` or `using` is blank, always: `change-type` is the one operation for every destructive type change, narrowing included, and each needs the conversion expression to succeed against existing rows. The other flags of `to` are not rendered; NOT NULL is a separate non-destructive operation.

### DATABASE-CORE-DECLARATIVE-5 — A Declarative entry renders its operation through the dialect and executes every statement in order
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-1

`ChangeLogEntry.Declarative(id, checksum, operation).apply(connection, dialect)` calls `Dialect.changeLogDdl(operation)` and executes each returned statement, in order, as a plain `Statement`; a failure propagates and stops at that statement. `id` and `checksum` are carried verbatim and equality is structural.

### DATABASE-CORE-DECLARATIVE-6 — RawStatement executes one SQL statement verbatim
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-1

`ChangeLogEntry.RawStatement(id, checksum, sql)` runs `sql` as a single plain `Statement`, ignoring the dialect.

### DATABASE-CORE-DECLARATIVE-7 — ChangeLogEntry.apply takes the dialect as well as the connection
- **kind:** info

`ChangeLogEntry.apply` takes the connection and the dialect. `ChangeLogRunner` already resolves the dialect before reaching an entry; `RawStatement` and `JavaClassEntry` ignore the parameter.

### DATABASE-CORE-DECLARATIVE-8 — PostgresDialect renders the operations by single statements and reuses the seeding triple for add-column
- **kind:** info
- **depends:** DATABASE-CORE-DECLARATIVE-1, DATABASE-POSTGRES-CHANGELOG-7, DATABASE-POSTGRES-CHANGELOG-8

The rendering is DATABASE-POSTGRES-CHANGELOG-7 and DATABASE-POSTGRES-CHANGELOG-8: rename and drop operations and `ChangeType` render to one statement each (`ALTER TABLE ... RENAME COLUMN ... TO ...`, `RENAME TO`, `DROP COLUMN` and `DROP TABLE` without `CASCADE`, `ALTER COLUMN ... TYPE ... USING (...)` with the type from the same `physicalType()` mapping as `AlterColumnLength`). `AddColumn` renders the seeding triple by reusing `SchemaOperation.AddColumn`, `BackfillColumn` and `SetNotNull` through the dialect's own `ddl`, with `Fill.Constant` reusing the literal rendering (LONG only) and `RandomUuid` reusing `externalIdBackfillDdl`'s `uuidv7()::text`; the final `SetNotNull` is skipped for a nullable column.

### DATABASE-CORE-DECLARATIVE-9 — Every destructive kind the strict classifier names has a covering operation, and a rename or retype is one entry
- **kind:** req
- **depends:** DATABASE-CORE-DECLARATIVE-2, DATABASE-STRICT-3

`DropColumn`, `DropTable` and a user `NOT NULL` `AddColumn` are each covered by a `ChangeLogOperation` kind, and the two shapes the strict suggestion text names for a vanished and appeared pair, a rename (`RenameColumn`, `RenameTable`) and a same-column type mismatch (`ChangeType`), are each representable as ONE entry rather than a drop and an add.
