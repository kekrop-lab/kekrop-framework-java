### BYTECODE-RECORDS-1 — A record's components, fields, constructors, static initializer, methods and type parameters are read and written in full
- **kind:** req
- **depends:** BYTECODE-OPACITY-4, MODEL-RECORDS-2

The read of a `ClassModel` that is a record populates the `KekropRecord` with its record components, their backing fields, constructor(s), static initializer, methods (accessors and explicit alike; an accessor carries no distinguishing flag and is read like any other method) and type parameters, and `ClassEmitter` writes them back. Constructors, static initializer and methods carry opaque bodies (BYTECODE-OPACITY-4) through the same member walk a plain class uses.

### BYTECODE-RECORDS-2 — A record component is read as a RecordComponent attribute and written as the attribute plus its private final backing field
- **kind:** req
- **depends:** BYTECODE-RECORDS-1, BYTECODE-PROBES-2

Read: each `RecordComponentInfo` of the `RecordAttribute` is walked (name, descriptor, its attributes, like a `FieldModel`); the erased type primes the builder at once and the `Signature` attribute, when present, is decoded later against the record's own type-parameter scope. Declaration annotations are collected as `AnnotationProbe` does (BYTECODE-PROBES-2). Write: `RecordComponentEmitter` emits the `RecordComponent` attribute with its annotations, and separately the implicit backing field; a component is two bytecode facts, not one. Both are driven by `ClassEmitter#emitRecordComponents`.

### BYTECODE-RECORDS-3 — An instance field is a record backing field only if it matches a component by name and erased descriptor and is exactly private final
- **kind:** req
- **depends:** BYTECODE-RECORDS-1, BYTECODE-ENUMS-3

The split never discriminates by name alone, the same principle as the enum read path (BYTECODE-ENUMS-3). A `static` field is never a backing field, whatever its name: it goes to `KekropRecord.getStaticFieldMap()`. Any other instance field, whether no component of that name exists, the name matches but the descriptor does not, or the access is not `private final`, is invalid input and fails fast with a `KekropStructureException` naming which of the three checks failed, wrapped into `BytecodeException` by `ClassModelVisitor#getResult()`; it is never silently dropped.

### BYTECODE-RECORDS-4 — The record write emits only the static field map in the fields phase
- **kind:** req
- **depends:** BYTECODE-RECORDS-3

The `KekropRecord` branch of `ClassEmitter#emitFields` writes only `getStaticFieldMap()`; a component's backing field is never emitted a second time, since `emitRecordComponents` already wrote it. A component's declaration annotations are not fanned out onto its backing field on write.

### BYTECODE-RECORDS-5 — A record's own type parameters are read from the class Signature and written through classSignature
- **kind:** req
- **depends:** BYTECODE-RECORDS-1, BYTECODE-GENERICS-1, BYTECODE-GENERICS-2

Read: `buildRecord` decodes the class `Signature` like `buildInterface`: the superclass part is always the implicit, non-generic `java.lang.Record` and is discarded, while the formal type parameters and generic interfaces are authoritative. Every component's and method's own generic signature resolves against this scope. Write: the `KekropRecord` header keeps the original class `Signature` (BYTECODE-GENERICS-1) or builds one through `SignatureEmitter#classSignature` with `java.lang.Record` as the superclass argument; `classSignature` returns `null` for a non-generic record, so an ordinary record's bytecode is unchanged.

### BYTECODE-RECORDS-6 — A generic component that references the record's own type variable reads without failing
- **kind:** req
- **depends:** BYTECODE-RECORDS-5

For example `record Box<T>(T value)` or a component `List<T>`: the type variable resolves against the record's now-real scope (`classScopeNames`) instead of the empty scope an enum uses.

### BYTECODE-RECORDS-8 — A component and a static field never share a name, enforced by the model builder
- **kind:** info
- **depends:** BYTECODE-RECORDS-3, MODEL-RECORDS-8

JLS §8.10.3 forbids a record field, static or not, from sharing a component's name; `KekropRecordBuilder` enforces it symmetrically in either add order (MODEL-RECORDS-8). A static field that shares a component's name is refused there, never misread as a backing field.
