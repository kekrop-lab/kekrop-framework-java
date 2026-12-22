### BYTECODE-MODIFIERS-1 — AccessLevel and KekropModifier map one-to-one to access flags where a flag exists
- **kind:** req
- **depends:** BYTECODE-SEALING-1

Visibility: `PUBLIC` to `ACC_PUBLIC`, `PRIVATE` to `ACC_PRIVATE`, `PROTECTED` to `ACC_PROTECTED`, `PACKAGE_PRIVATE` to no flag.
Modifiers: `STATIC` `ACC_STATIC`, `ABSTRACT` `ACC_ABSTRACT`, `FINAL` `ACC_FINAL`, `VOLATILE` `ACC_VOLATILE`, `TRANSIENT` `ACC_TRANSIENT`, `SYNCHRONIZED` `ACC_SYNCHRONIZED`, `NATIVE` `ACC_NATIVE`, `STRICTFP` `ACC_STRICT`. `SEALED` and `NON_SEALED` have no flag (BYTECODE-SEALING-1).

### BYTECODE-MODIFIERS-2 — fromAccessFlags decodes the three location-overloaded bits by AccessContext
- **kind:** req

Decoding takes the bytecode location (type, field or method) as a context. Only three bits depend on the context: `0x0020` is `ACC_SUPER` (dropped) for a type and `SYNCHRONIZED` for a method; `0x0040` is `VOLATILE` for a field and `ACC_BRIDGE` (dropped) for a method; `0x0080` is `TRANSIENT` for a field and `ACC_VARARGS` (dropped) for a method. Every other modelled bit decodes identically in all contexts. A context-free decoder is provably wrong, for example `ACC_SUPER` set on virtually every class must not read as a modifier.

### BYTECODE-MODIFIERS-3 — Flags with no model home are dropped on read in every context
- **kind:** req
- **depends:** BYTECODE-MODIFIERS-2, BYTECODE-HEADER-1

`ACC_SYNTHETIC`, `ACC_MANDATED` and `ACC_DEPRECATED` are dropped in every context, as are the kind flags `ACC_INTERFACE`, `ACC_ENUM`, `ACC_ANNOTATION`, `ACC_RECORD` and `ACC_MODULE`; the kind flags are carried by the class kind (BYTECODE-HEADER-1), so they are not lost.

### BYTECODE-MODIFIERS-4 — toAccessFlags is context-free
- **kind:** req

The model is source-level and carries only location-valid modifiers, so the write direction is unambiguous: `toAccessFlags(ReadOnlyKekropModifierList)` needs no context.

### BYTECODE-MODIFIERS-5 — The class-level reader drops kind-implied flags and the writer re-derives them from the subtype
- **kind:** req

The class kind forces access bits the JVM always sets: `ACC_ABSTRACT` on every interface and annotation type, `ACC_FINAL` on an enum or a record. They are redundant with the chosen subtype, so a read-built and a user-built model of the same kind agree on `modifierList`. The drop and the re-derivation live in `ClassModelVisitor` and `ClassEmitter`, never in `ModifierMapper`, which stays kind-agnostic.

### BYTECODE-MODIFIERS-6 — The per-subtype modifier rule is the model builders' rule, with the kind-implied flags dropped on read
- **kind:** req
- **depends:** BYTECODE-MODIFIERS-5, BYTECODE-HEADER-6, MODEL-MODIFIERS-1

The modifier rules per class kind are those of the model builders (MODEL-MODIFIERS-1). Plain class: kept as decoded. Interface and annotation type: read drops `ABSTRACT`. Enum: read drops `FINAL`, which is mandatory because the builder rejects a final enum otherwise. Record: read keeps `FINAL` because the model carries it anyway. The write-side flags are in BYTECODE-HEADER-6.

### BYTECODE-MODIFIERS-7 — Flags with no model representation are lost on read by design
- **kind:** info
- **depends:** BYTECODE-MODIFIERS-3, BYTECODE-BRIDGES-1, BYTECODE-RELOCATION-3, BYTECODE-GAPS-2

`ACC_SYNTHETIC`, `ACC_BRIDGE`, `ACC_VARARGS`, `ACC_MANDATED`, `ACC_SUPER` and the `Deprecated` attribute have nowhere to land in the model, so a read is round-trip-lossy for them. `ACC_VARARGS`, `ACC_BRIDGE` and `ACC_SYNTHETIC` are the flags most likely to matter. A bridge method is therefore skipped on read (BYTECODE-BRIDGES-1), and an opaque method copied verbatim carries its flags over from its source (BYTECODE-RELOCATION-3). A write takes `ACC_VARARGS` and `Deprecated` back from the original bytes (BYTECODE-GAPS-2).

### BYTECODE-MODIFIERS-8 — The order of a decoded modifier list is not contracted
- **kind:** info

`access` is an orderless bitset and a decoded list has no source order to recover. Implementations should emit in `KekropModifier` declaration order for output determinism, but callers must not rely on order: only set membership plus `AccessLevel` is contracted.

### BYTECODE-MODIFIERS-9 — The kind-implied drop is the same canonicalization as ACC_SUPER
- **kind:** info
- **depends:** BYTECODE-MODIFIERS-5, BYTECODE-SEALING-2, BYTECODE-HEADER-5

A bit owned by location or kind is not carried as a free-standing modifier. The same holds for `SEALED`, owned by the `PermittedSubclasses` attribute (BYTECODE-SEALING-2), and the implied `Annotation` interface of an annotation type (BYTECODE-HEADER-5).
