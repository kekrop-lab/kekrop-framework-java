### DATABASE-HANDLER-VALIDATION-1 — A primitive entity field is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

An `@Attribute` field declared with a primitive Java type is reported as a violation: only wrapper and reference types are accepted.

### DATABASE-HANDLER-VALIDATION-2 — A final @Attribute field is a build error because the generated hydration writes it outside the constructor
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

The generated `kekropFromRow` assigns every attribute field outside `<init>`, which the JVM specification forbids for a `final` field.

### DATABASE-HANDLER-VALIDATION-3 — An attribute whose logical name resolves to id is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-NAMING-1, DATABASE-ANNOTATION-10

The surrogate id column is implicit and framework-owned (there is no `@Id`, DATABASE-ANNOTATION-10). The check is on the resolved logical name: an explicit `@Attribute(name = "id")` is caught off a differently named field, while a field literally called `id` that is explicitly renamed away is allowed.

### DATABASE-HANDLER-VALIDATION-4 — An attribute whose logical name resolves to version is a build error, explicit or by default
- **kind:** req
- **depends:** DATABASE-HANDLER-NAMING-1, DATABASE-HANDLER-TIMESTAMP-7

The implicit version column is framework-owned like the id, and a user attribute with that name would duplicate the reserved `AttributeMeta` baked into every entity. The ban is unconditional, unlike the timestamp and external-id bans (DATABASE-HANDLER-TIMESTAMP-7).

### DATABASE-HANDLER-VALIDATION-5 — A length, precision or scale that the column type does not accept is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

By `ColumnType.ParameterKind`: `NONE` accepts none of the three (a declared `length`, or a `precision` or `scale`, is a violation), `LENGTH` accepts only `length` (a `precision` or `scale` is a violation), `PRECISION_SCALE` accepts only `precision` and `scale` (a `length` is a violation). An unspecified member is `-1` in the compiled annotation.

### DATABASE-HANDLER-VALIDATION-6 — An unrecognized @Attribute type constant is one violation and skips only that field's type-dependent checks
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

A constant name that `ColumnType` does not know means the compiled `@Attribute` and this handler's `kekrop-database` dependency come from different releases. The violation is addressed and non-fatal: the parameter-applicability, `ENUM` and `references` checks need a resolved type and are skipped for that field, while the rest of the entity is still walked.

### DATABASE-HANDLER-VALIDATION-7 — A references attribute must be LONG and its target must be a compiled @Table entity of this build
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2, DATABASE-HANDLER-DONOR-9

A `references` member on a non-`LONG` attribute is a violation (every foreign key reference is `LONG` onto an id). A target that carries no `@Table`, and a target that is not a compiled class of this build at all (the caught `EngineException` of the read-only neighbour lookup), are each an addressed violation, and the sweep continues. A self-reference is accepted. A target resolved from a `referencesParameter` (DATABASE-HANDLER-DONOR-9) is checked by these same rules at the entity's own build, and a violation is addressed against the entity.

### DATABASE-HANDLER-VALIDATION-8 — An explicit references = void.class is not a reference
- **kind:** req
- **depends:** DATABASE-HANDLER-VALIDATION-7

The `void.class` default is never stored in bytecode; an explicit `void.class` is redundant with it, and the attribute is treated as an ordinary one. An explicit `referencesParameter = ""` is likewise redundant with its default.

### DATABASE-HANDLER-VALIDATION-9 — An @Index column must name a logical attribute name visible in the entity's chain
- **kind:** req
- **depends:** DATABASE-HANDLER-NAMING-1

Each `@Index.columns()` entry must equal the explicit `name()` or the derived snake_case default of an `@Attribute` declared on the entity or on any `@TableSuperclass` donor of its chain, otherwise the violation is `matches no @Attribute visible in this entity's @TableSuperclass chain`. Naming the Java field instead of an overriding `name()` still fails. A non-`String` entry in the compiled annotation is an addressed violation.

### DATABASE-HANDLER-VALIDATION-10 — Two attributes resolving to the same logical name are a build error naming both fields
- **kind:** req
- **depends:** DATABASE-HANDLER-NAMING-1, DATABASE-HANDLER-DONOR-5

Without the check the second field would silently overwrite the first in the name map while both stayed in the attribute list, baking two `AttributeMeta` entries with one name, an unreachable duplicate arm in `kekropAttributeValue` and two Java fields hydrated from one column, with no diagnostic anywhere. The check also spans the donor chain (DATABASE-HANDLER-DONOR-5).

### DATABASE-HANDLER-VALIDATION-11 — An entity with no no-arg constructor is a build error, whatever the constructor's access level
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

`kekropFromRow` instantiates through the no-arg constructor from inside the same class, so even a `private` one is accessible. The check fires only when the entity declares an explicit constructor and none without parameters (a non-static nested class has only an enclosing-instance constructor, so it fails here too).

### DATABASE-HANDLER-VALIDATION-12 — A nested entity class is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

A nested class's binary name contains `$`, so deriving the table name would silently produce an invalid SQL identifier such as `outer$inner`. The check is a literal `$` scan of the qualified name and closes the gap that the constructor check leaves for a static nested class.

### DATABASE-HANDLER-VALIDATION-13 — A field or method named like a generated kekrop member is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

The reserved set holds 21 names, checked against every declared field (annotated or not) and every declared plain method: the mapping four `kekropId`, `kekropFromRow`, `kekropAttributeValue`, `kekropWriteId`; the hook six `kekropBeforeInsert`, `kekropBeforeUpdate`, `kekropBeforeDelete`, `kekropSnapshot`, `kekropSnapshotValue`, `kekropRefreshSnapshot`; the version three `kekropVersion`, `kekropVersionValue`, `kekropWriteVersion`; the donor two `kekropHydrateAttributes`, `kekropCopySnapshotFields`; the row-flag four `kekropCreatedAt`, `kekropUpdatedAt`, `kekropWriteCreatedAt`, `kekropWriteUpdatedAt`; and `kekropExternalId`, `kekropWriteExternalId`.

### DATABASE-HANDLER-VALIDATION-14 — The reserved member names are reserved for every entity, whether or not it uses the matching feature
- **kind:** info
- **depends:** DATABASE-HANDLER-VALIDATION-13, DATABASE-HANDLER-DONOR-5

Adding a hook, a donor or a flag later therefore never turns a previously legal field or method name into a sudden collision. A donor is held to the same set (DATABASE-HANDLER-DONOR-5).

### DATABASE-HANDLER-VALIDATION-15 — A malformed compiled annotation value is an addressed violation or exception and never a raw cast error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2

A `length`, `precision` or `scale` stored as a non-`Integer` is a violation (`carries a stored value of type X, not Integer`) and counts as `-1`; a non-`String` `@Index.columns` entry is a violation; a non-`String` `name()` or `where` is a thrown addressed `KekropDatabaseException`. The reported type text is null-safe.

### DATABASE-HANDLER-VALIDATION-16 — A class carrying an unrelated annotation is not confused with a @Table entity
- **kind:** req
- **depends:** DATABASE-HANDLER-STRUCTURE-2, FRAMEWORK-MATCHING-1

Annotation types are matched structurally by qualified name (FRAMEWORK-MATCHING-1), so a `@Table`-named annotation from another package, or a class carrying another annotation, is not handled.

### DATABASE-HANDLER-VALIDATION-17 — The Java type of an attribute field is not checked against its logical type at build time, except for JSONB, UUID and BYTES
- **kind:** info
- **depends:** DATABASE-HANDLER-VALIDATION-18, DATABASE-HANDLER-VALIDATION-24, DATABASE-TYPE-18

The hydration reader is chosen by the logical type and its result is assigned straight into the field with no defensive cast. Apart from `JSONB` (DATABASE-HANDLER-VALIDATION-18), `UUID` (DATABASE-TYPE-18) and `BYTES` (DATABASE-HANDLER-VALIDATION-24), a field genuinely mismatching its own `@Attribute.type()` yields a bytecode-level type error at generation time; it is not a build-time diagnostic.

### DATABASE-HANDLER-VALIDATION-18 — A JSONB attribute on a field that is not a String is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2, DATABASE-HANDLER-VALIDATION-5, DATABASE-TYPE-15

A field whose `@Attribute.type()` is `JSONB` and whose Java type is not `String` is a violation addressed by entity class, field, the logical type and the expected `String`, reported in the same complete pass as every other violation. A `length`, `precision` or `scale` on a `JSONB` attribute is a violation by the rule of DATABASE-HANDLER-VALIDATION-5.

### DATABASE-HANDLER-VALIDATION-19 — A donor attribute's referencesParameter must be the only reference member, name a type parameter of that donor and sit on a LONG attribute
- **kind:** req
- **depends:** DATABASE-HANDLER-VALIDATION-7, DATABASE-HANDLER-DONOR-6

At the donor's own build each of these is an addressed violation naming the donor class and the attribute, reported in the same complete pass as every other violation: `referencesParameter` together with a non-`void` `references`; a `referencesParameter` that names no type parameter declared by that donor class itself (a parameter of another class, or a misspelt name); a `referencesParameter` on an attribute whose `type` is not `LONG`.

### DATABASE-HANDLER-VALIDATION-20 — referencesParameter on an own field of a @Table class is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-VALIDATION-19

A `@Table` class cannot be extended by another `@Table` class, so nothing could bind the parameter; a `referencesParameter` on a field the `@Table` class declares itself is an addressed violation naming the entity class and the attribute.

### DATABASE-HANDLER-VALIDATION-21 — An entity's binding of a donor parameter reference must be reachable, concrete and a @Table class
- **kind:** req
- **depends:** DATABASE-HANDLER-VALIDATION-7, DATABASE-HANDLER-DONOR-9

At the entity's own build, each of these is a violation addressed against the entity class and naming the attribute, never against the donor: the entity's supertype chain reaches the donor through a raw supertype (no type arguments); the substituted argument is still a type variable (the entity is itself generic); the substituted argument is not a `@Table` class.

### DATABASE-HANDLER-VALIDATION-22 — A BYTES length of 0 or below -1, and a references on a BYTES attribute, are build errors naming the entity and the attribute
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2, DATABASE-HANDLER-VALIDATION-5, DATABASE-HANDLER-VALIDATION-7, DATABASE-TYPE-22

A `BYTES` attribute whose `length` is `0` or below `-1` is a violation addressed by entity class and attribute, naming the declared value; `-1` (no limit) and any positive `length` are accepted, and `precision` or `scale` stay violations by DATABASE-HANDLER-VALIDATION-5. A `references` (or `referencesParameter`) on a `BYTES` attribute is a violation addressed by entity class and attribute, because a reference must be `LONG` (DATABASE-HANDLER-VALIDATION-7). Both are reported in the same complete pass as every other violation, for a `@Table` entity and for a `@TableSuperclass` donor alike.

### DATABASE-HANDLER-VALIDATION-23 — A collation on an attribute that is not STRING or TEXT is a build error naming the entity and the attribute
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2, DATABASE-COLLATION-1

A non-empty `@Attribute.collation()` on an attribute whose `type()` is neither `STRING` nor `TEXT` is a violation addressed by entity class, field and attribute name and the logical type, reported in the same complete pass as every other violation. An empty collation is never a violation.

### DATABASE-HANDLER-VALIDATION-24 — A BYTES attribute must sit on a byte[] field and a byte[] field must carry BYTES, each a build error naming the entity and the attribute
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-2, DATABASE-HANDLER-VALIDATION-18, DATABASE-TYPE-21

A field whose `@Attribute.type()` is `BYTES` and whose Java type is not `byte[]`, and an `@Attribute` on a `byte[]` field whose logical type is not `BYTES`, are each a violation addressed by entity class, field, the logical type and the expected `byte[]`, reported in the same complete pass as every other violation and for a `@Table` entity and a `@TableSuperclass` donor alike, as DATABASE-HANDLER-VALIDATION-18 does for `JSONB`.
