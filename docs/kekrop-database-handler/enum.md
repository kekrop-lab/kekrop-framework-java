### DATABASE-HANDLER-ENUM-1 — An ENUM attribute's field type must be a compiled enum, verified against the resolved class and not trusted off the declared type
- **kind:** req
- **depends:** ENGINE-NEIGHBOR-12

The field's own declared type is resolved through the read-only `Context.neighbor(qName)` (this module's `classesDir` first, the compile classpath as a fallback; it reads through the Class-File API and never classloads, ENGINE-NEIGHBOR-12). The neighbour returns a `KekropEnum` exactly when `ACC_ENUM` is set, so `instanceof KekropEnum` is a genuine is-an-enum check; any other type is a violation.

### DATABASE-HANDLER-ENUM-2 — An ENUM field type absent from both classesDir and the compile classpath is one addressed violation and the sweep continues
- **kind:** req
- **depends:** DATABASE-HANDLER-ENUM-1, DATABASE-HANDLER-VALIDATION-7

The caught `EngineException` becomes a collected violation, addressed exactly like the `references` neighbour-lookup failure (DATABASE-HANDLER-VALIDATION-7).

### DATABASE-HANDLER-ENUM-3 — Every constant name of the enum must fit the attribute's effective length
- **kind:** req
- **depends:** DATABASE-HANDLER-ENUM-1, DATABASE-TYPE-12, DATABASE-TYPE-3

The effective length is the declared `length` or `ColumnType.defaultLength()` when unspecified, the value baked into the column's metadata. A constant whose `name()` is longer is a violation naming the field, the offending constant and both lengths.

### DATABASE-HANDLER-ENUM-4 — There is no enumClass annotation member because the field's own type is the enum class
- **kind:** info

The analogy with `references()` does not transfer, since a foreign-key field's own type cannot name the referenced entity, while an enum field's type is the enum class.

### DATABASE-HANDLER-ENUM-5 — The constants come from the read side of kekrop-bytecode and the handler filters nothing itself
- **kind:** info
- **depends:** DATABASE-HANDLER-ENUM-3

The read side already excludes the synthetic `$VALUES` backing array, detected by its flags and never by its compiler-chosen name, so every entry the handler iterates is a declared constant in ordinal order.

### DATABASE-HANDLER-ENUM-6 — The write side passes the enum constant through unchanged and exactly one end converts it
- **kind:** req

`kekropAttributeValue` returns the enum constant itself, boxed to `Object` like every other attribute. The conversion to `name()` happens once, in `CrudExecutor#bindableValueOf` (`kekrop-database-core`); a second conversion in the generated code would double-encode the value, so the codegen deliberately does nothing extra on the write path.

### DATABASE-HANDLER-ENUM-7 — The read side hydrates through JdbcValues.enumValue with the field's enum class and a checkcast, and a NULL column assigns null
- **kind:** req

The generated hydration is `(EnumType) JdbcValues.enumValue(row, "column", EnumType.class)`: the class literal is taken from the field's own declared type, and a present-but-`NULL` column assigns `null` (`JdbcValues.enumValue`'s contract). The same path serves an `ENUM` attribute declared on a `@TableSuperclass` donor.

### DATABASE-HANDLER-ENUM-8 — The generated call declares the erased java.lang.Enum return type and a reference-target cast narrows it
- **kind:** info
- **depends:** DATABASE-HANDLER-ENUM-7, ENGINE-EXTERNAL-7

`JdbcValues.enumValue` is generic in the enum type, and the compiled signature erases that type parameter to `Enum`, so the generated call declares `java.lang.Enum` as its return type and an explicit cast narrows the result to the field's own enum type: `kekrop-bytecode` never inserts an implicit narrowing cast for a reference type.

### DATABASE-HANDLER-ENUM-9 — The baked AttributeMeta carries the enum class literal for an ENUM attribute and a (Class) null cast for every other type
- **kind:** req

The baked `AttributeMeta` carries the enum class literal for an `ENUM` attribute and a `(Class) null` cast for every other type, because the startup validation scan reads registered metadata and not generated code.
