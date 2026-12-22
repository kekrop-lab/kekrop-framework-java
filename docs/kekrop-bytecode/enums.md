### BYTECODE-ENUMS-1 — An enum read splits its fields into enum constants and ordinary fields in classfile order
- **kind:** req
- **depends:** BYTECODE-ENUMS-9

The enum read splits the `FieldModel`s into `KekropEnum.getEnumConstantList()` and `KekropEnum.getFieldMap()`, in the order `ClassModel.fields()` lists them, which is classfile declaration order and therefore ordinal order for constants (JVMS §4.5/§4.8). An enum with no constants reads an empty constant list. Each constant also carries its own field annotations (BYTECODE-ENUMS-9).

### BYTECODE-ENUMS-2 — Only a constant's name and annotations are recovered, not its constructor arguments or class body
- **kind:** info
- **depends:** BYTECODE-ENUMS-1, BYTECODE-ENUMS-9, BYTECODE-OPACITY-1

A constant's constructor arguments and any constant-specific class body (`SOME_CONSTANT { ... }`) live in the opaque `<clinit>` and anonymous-subclass bytes this module does not decode (BYTECODE-OPACITY-1), and are not modelled. A constant's name and its annotations (BYTECODE-ENUMS-9) are the only per-constant data recovered.

### BYTECODE-ENUMS-3 — A constant is recognised by its own ACC_ENUM bit, never by name
- **kind:** req
- **depends:** BYTECODE-ENUMS-1

The per-field `ACC_ENUM` bit, read directly off the field's raw access flags, marks a real constant, including one with a class body whose descriptor is an anonymous subclass. The compiler-chosen name of the backing array `$VALUES` is a javac convention, not a JVMS guarantee, and is never matched.

### BYTECODE-ENUMS-4 — Compiler-generated enum fields are excluded by ACC_SYNTHETIC and user fields are kept
- **kind:** req
- **depends:** BYTECODE-ENUMS-3

`$VALUES` and any other compiler-generated field are excluded because they carry `ACC_SYNTHETIC`, not by name. A field with neither `ACC_ENUM` nor `ACC_SYNTHETIC` is a genuine user-declared field (a `static final` one included, ordinary state and never mistaken for a constant) and goes into `getFieldMap()` as `buildPlain` reads a plain class's fields.

### BYTECODE-ENUMS-5 — The ACC_ENUM route reads at the field visitor and leaves ModifierMapper untouched
- **kind:** info
- **depends:** BYTECODE-ENUMS-3, BYTECODE-FIELDS-9

`ModifierMapper.fromAccessFlags` drops `ACC_ENUM` as a kind-only flag with no `KekropModifier` counterpart; widening it would need a new `KekropModifier`, a `kekrop-model` change. `FieldModelVisitor` instead carries the raw bitset beside the decoded list (BYTECODE-FIELDS-9), the smaller additive change that needs no second module.
An enum cannot declare type parameters (JLS §8.9), so a field's generic signature resolves against an empty scope, unlike `buildPlain` and `buildInterface`.

### BYTECODE-ENUMS-6 — Writing an enum or interface model that carries fields or constants fails with BytecodeException
- **kind:** req
- **depends:** BYTECODE-FACADE-2

`ClassEmitter#emitFields` refuses with a `BytecodeException` naming the class and what it carries whenever a `KekropEnum`'s field map or enum-constant list, or a `KekropInterface`'s field map, is non-empty. There is no write-side enum or interface field emitter, and `KekropInterface`'s builder has always accepted fields (constants).

### BYTECODE-ENUMS-7 — An enum or interface carrying no fields or constants still writes as before
- **kind:** req
- **depends:** BYTECODE-ENUMS-6

The guard is on the data the emitter cannot serialise, never merely on the class's kind.

### BYTECODE-ENUMS-8 — The write guard exists so a lossy write never returns a structurally valid but wrong class
- **kind:** info
- **depends:** BYTECODE-ENUMS-6, BYTECODE-FACADE-3

An ordinary enum's constants are populated by default on read, so silently dropping them on write would return a class that is structurally valid but semantically wrong: every field and constant gone, no exception. That would collide with the "no partial output on failure" rule (BYTECODE-FACADE-3), so the writer refuses instead and needs no enum emitter.

### BYTECODE-ENUMS-9 — An enum constant reads its own runtime-visible and runtime-invisible annotations with their element values
- **kind:** req
- **depends:** BYTECODE-ENUMS-1, BYTECODE-ENUMS-3, BYTECODE-ENUMS-4, BYTECODE-ENUMS-6, BYTECODE-ANNOTATIONS-1, BYTECODE-ANNOTATIONS-2, MODEL-NODES-3

Each constant's annotation map is filled from the annotations on its own field, in both retentions (`RuntimeVisibleAnnotations` and `RuntimeInvisibleAnnotations`), by the same decoding a field's annotations go through (BYTECODE-ANNOTATIONS-1, BYTECODE-ANNOTATIONS-2), so a `String` element such as `@Code("skill.athletics")` reads back with its exact value. A constant with no annotations reads an empty map. Constant order, the split from ordinary fields and the exclusion of synthetic fields are as BYTECODE-ENUMS-1, BYTECODE-ENUMS-3 and BYTECODE-ENUMS-4 state. It applies to an enum read from any class file, including one that reaches the build only as a compile-classpath neighbour. The write side is unchanged (BYTECODE-ENUMS-6).
