### DATABASE-CORE-OPERATION-1 — SchemaOperation is a sealed hierarchy of exactly fourteen records
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-2

`CreateTable(TableMeta)`, `AddColumn`, `DropColumn`, `AlterColumnLength`, `AlterColumnNotNull`, `BackfillColumn`, `SetNotNull`, `BackfillGeneratedExternalId`, `BackfillGeneratedTimestamp`, `CreateIndex`, `DropIndex`, `AddForeignKey`, `DropForeignKey` and `DropTable`. The hierarchy is sealed.

### DATABASE-CORE-OPERATION-2 — Every table value is the physical prefixed name and a new kind is a compile error in each dialect switch
- **kind:** info
- **depends:** DATABASE-CORE-OPERATION-1, DATABASE-CORE-DIALECT-2

That includes the embedded `TableMeta.name()` inside `CreateTable`, which the reconciler builds with the physical name substituted for exactly this operation (a `TableMeta` otherwise always carries the logical name); prefixing stays core's job. The sealed hierarchy makes a dialect's `switch` over it exhaustive: accepted in-lockstep growth (DATABASE-CORE-DIALECT-2).

### DATABASE-CORE-OPERATION-3 — BackfillColumn rejects a seed value of a Java type its column type does not accept
- **kind:** req
- **depends:** DATABASE-CORE-OPERATION-1

`KekropDatabaseException` naming the column, the value's class and the `ColumnType`, independent of whether any dialect implements literal rendering for that type, including a type with no dialect rendering yet; a value of the column's own Java type is accepted, and so is a constant-specific enum subclass for an `ENUM` column.

### DATABASE-CORE-OPERATION-4 — ActualTable is the introspected counterpart of TableMeta with the id state, unmappable columns, indexes and foreign keys
- **kind:** info
- **depends:** DATABASE-CORE-OPERATION-1

`ActualTable(physicalName, meta, idState, unmappableColumns, indexes, foreignKeys)`: `meta.name()` is the logical, prefix-stripped name; `meta.attributes()` are user columns plus the implicit `version` column, never the id and never an unmappable column; `meta.indexes()` is always empty and every attribute's `referenceTable` is `null`, because index truth lives in `indexes` (with physical names) and foreign-key truth in `foreignKeys`, addressed by column. The lists are defensive unmodifiable copies; the record trusts the dialect that produced it.

### DATABASE-CORE-OPERATION-5 — NamedIndex and NamedForeignKey carry the physical name the desired side omits
- **kind:** info
- **depends:** DATABASE-CORE-OPERATION-4

`NamedIndex(name, definition)` and `NamedForeignKey(name, column, referencedTable)` are the actual-side counterparts of `IndexMeta` and of the reference half of `AttributeMeta`.

### DATABASE-CORE-OPERATION-6 — IdColumnState is OK, MISSING or MALFORMED and the dialect judges the physical shape
- **kind:** req
- **depends:** DATABASE-CORE-OPERATION-4

`IdColumnState` is an enum with exactly `OK`, `MISSING` and `MALFORMED`.
