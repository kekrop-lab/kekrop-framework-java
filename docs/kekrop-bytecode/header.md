### BYTECODE-HEADER-1 — read picks the KekropClass subtype from the access flags in a fixed order
- **kind:** req
- **depends:** BYTECODE-FACADE-1, BYTECODE-HEADER-6

Order: `ACC_ANNOTATION` gives `KekropAnnotationClass`; else `ACC_INTERFACE` gives `KekropInterface`; else `ACC_ENUM` gives `KekropEnum`; else `ACC_RECORD` gives `KekropRecord`; else `KekropPlainClass`. The order matters because an annotation type carries both `ACC_ANNOTATION` and `ACC_INTERFACE`. The writer sets the matching kind flags (BYTECODE-HEADER-6).

### BYTECODE-HEADER-2 — The class name converts between the internal form and the dotted qualified name
- **kind:** req
- **depends:** BYTECODE-HEADER-1, BYTECODE-TYPES-1

The header `name` (internal, `com/example/Foo`) maps to the dotted `qName` on read and back on write, through `TypeMapper`. The conversion is the translator's job, never the caller's.

### BYTECODE-HEADER-3 — A plain class maps java/lang/Object to a null superclass and loses ACC_SUPER
- **kind:** req
- **depends:** BYTECODE-HEADER-1

Only `KekropPlainClass` carries `superClassType`: bytecode `java/lang/Object` reads as `null`, and the writer emits `java/lang/Object` for `null`. `ACC_SUPER` is set on virtually every class and is dropped on read, never read as a modifier. The plain class interface list maps to `interfaces[]` in internal names.

### BYTECODE-HEADER-4 — The implied superclass of interface, annotation, enum and record is consumed on read and re-derived on write
- **kind:** req
- **depends:** BYTECODE-HEADER-1

For interface and annotation the bytecode `superName` is `java/lang/Object`, for an enum `java/lang/Enum`, for a record `java/lang/Record`. On read it is consumed and discarded (the subtype has no superclass slot); on write the writer emits it from the kind. Other interfaces map to the subtype's `withInterface` and back to `interfaces[]`.

### BYTECODE-HEADER-5 — The implied java.lang.annotation.Annotation interface of an annotation type is dropped on read and re-added on write
- **kind:** req
- **depends:** BYTECODE-HEADER-4, BYTECODE-MODIFIERS-5

Every annotation type lists `java/lang/annotation/Annotation` in its `interfaces[]`. The model has no interface slot on `KekropAnnotationClass`, so the entry is dropped on read and `ClassEmitter` re-adds it on write, exactly parallel to the implied flags (BYTECODE-MODIFIERS-5).

### BYTECODE-HEADER-6 — The write access is the model modifiers OR-ed with the flags the subtype implies
- **kind:** req
- **depends:** BYTECODE-HEADER-1

`access` = `ModifierMapper.toAccessFlags(modifiers)` OR the kind flags: interface `ACC_INTERFACE | ACC_ABSTRACT`; annotation `ACC_ANNOTATION | ACC_INTERFACE | ACC_ABSTRACT`; enum `ACC_ENUM | ACC_FINAL`; record `ACC_RECORD | ACC_FINAL`; plain class no extra flag. The enum is written final (an enum with constant bodies is out of the header scope). The kind-aware OR lives in `ClassEmitter`; `ModifierMapper` stays kind-agnostic.

### BYTECODE-HEADER-7 — A non-public interface or annotation type cannot be read and fails with BytecodeException
- **kind:** req
- **depends:** BYTECODE-HEADER-1, BYTECODE-FACADE-2, MODEL-MODIFIERS-1

`KekropInterface` and `KekropAnnotationClass` require `PUBLIC`, so a package-private (or otherwise non-public) interface or annotation type is not representable. `read` surfaces the model's `KekropStructureException` wrapped in `BytecodeException`, with no partial output.

### BYTECODE-HEADER-8 — The translator does not widen the non-public interface limit
- **kind:** info
- **depends:** BYTECODE-HEADER-7

Representing a non-public interface or annotation type would need a change in `kekrop-model`. Test fixtures for interfaces and annotations therefore use public types.

### BYTECODE-HEADER-9 — The header-level attributes beyond the access and names are covered by the topic files
- **kind:** info
- **depends:** BYTECODE-HEADER-1, BYTECODE-GENERICS-1, BYTECODE-ANNOTATIONS-1, BYTECODE-SEALING-1, BYTECODE-NESTING-1, BYTECODE-MODULES-1, BYTECODE-VERSION-1, BYTECODE-GAPS-2

Class `Signature` (type parameters, generic supertypes): BYTECODE-GENERICS-1. Annotations: BYTECODE-ANNOTATIONS-1. `PermittedSubclasses`: BYTECODE-SEALING-1. Nesting (`InnerClasses`, `NestHost`, `NestMembers`): BYTECODE-NESTING-1. Module descriptor: BYTECODE-MODULES-1. Class-file version: BYTECODE-VERSION-1. What a write carries over from the original bytes without modelling it, and what it drops: BYTECODE-GAPS-2.
