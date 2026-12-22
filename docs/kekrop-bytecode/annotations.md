### BYTECODE-ANNOTATIONS-1 — An annotation maps to its type, its visibility and its parameter values
- **kind:** req
- **depends:** BYTECODE-TYPES-1

`KekropAnnotation.getType()` maps to the annotation descriptor; `isVisible()` maps to the attribute that holds the annotation (`true` is `RuntimeVisibleAnnotations`, `false` is `RuntimeInvisibleAnnotations`, that is `@Retention`); the parameter map maps to the `AnnotationElement` list of the parsed `Annotation`, one per parameter. The standalone pair, a recursive read of the parsed `Annotation` and `AnnotationEmitter` (write), is reused for class, field, method, constructor, parameter, record-component and module annotations. A constructor's annotations are read through the same path as a method's and attached to its `KekropConstructor`, in both retentions.

### BYTECODE-ANNOTATIONS-2 — Parameter values cover every annotation-value form
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-1, BYTECODE-ANNOTATIONS-3, BYTECODE-ANNOTATIONS-4

On read, a `switch` over the sealed `AnnotationValue` covers every form: a constant (`OfBoolean`, `OfByte`, `OfChar`, `OfShort`, `OfInt`, `OfLong`, `OfFloat`, `OfDouble`, `OfString`) is a scalar `Boolean`/`Number`/`String`; `OfEnum` is an enum constant (BYTECODE-ANNOTATIONS-4); `OfClass` is a class literal, read as a `KekropType` of declared type `java.lang.Class`; `OfAnnotation` is a nested annotation, read recursively; `OfArray` is a value list (BYTECODE-ANNOTATIONS-3).

### BYTECODE-ANNOTATIONS-3 — A multi-element value list is an array
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-2

A value list of more than one element maps to an `AnnotationValue.OfArray` with one element per entry. On read, an `OfArray` of any component kind (primitive, `String`, enum, `Class`, nested annotation) becomes a multi-value list of that component type.

### BYTECODE-ANNOTATIONS-4 — An enum-valued parameter is the pair of enum type and constant name
- **kind:** req

Read: an `AnnotationValue.OfEnum` (its class descriptor and constant name) becomes `new KekropEnumConstantRef(TypeMapper.fromDescriptor(descriptor), constantName)`, with `valueType` the enum's `KekropComplexType`. Write: an enum element is emitted from `TypeMapper.toDescriptor(enumType)` and the constant name. A live `java.lang.Enum<?>` is never built.

### BYTECODE-ANNOTATIONS-5 — A live Enum is not reconstructible on read because that would classload user code
- **kind:** info
- **depends:** BYTECODE-ANNOTATIONS-4, FRAMEWORK-MATCHING-2

The class file stores an enum element as two names, the enum type's descriptor and the constant's name. Building the object would need `Enum.valueOf(SomeEnum.class, name)`, which classloads user code, forbidden by FRAMEWORK-MATCHING-2. Name-based storage is also consistent with the rest of the model (types stored as dotted names) and with `EnumLiteralExpression`, which already stores `(enumType, enumConstantName)`.

### BYTECODE-ANNOTATIONS-6 — An enum-valued annotation parameter is held in a structural KekropEnumConstantRef, not in the expression tree
- **kind:** info
- **depends:** BYTECODE-ANNOTATIONS-4, MODEL-ANNOTATIONS-1

A dedicated structural holder, `KekropEnumConstantRef`, is used instead of reusing `EnumLiteralExpression`, so annotations do not depend on the behavioural expression tree. The holder is immutable, with a package-private constructor, a builder and content-based `equals`/`hashCode`. `KekropAnnotationParameter.getEnumConstant()` returns it, and the validation of a complex value checks `instanceof KekropEnumConstantRef` against the declared `valueType`. It is the model-side counterpart of BYTECODE-ANNOTATIONS-4 (MODEL-ANNOTATIONS-1).

### BYTECODE-ANNOTATIONS-7 — A single-element array and a scalar are indistinguishable, so a one-element array is written back as a scalar
- **kind:** req

The model stores a parameter as `valueType` plus a value list, so `x` and `{x}` are both a list of size 1. On write a size-1 list is emitted as a scalar element, a larger list as an array: `write(read(@Foo({x})))` yields `@Foo(x)`. The model is not widened.

### BYTECODE-ANNOTATIONS-8 — An empty array is still written as an array and reads with an Object sentinel component type
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-7

A size-0 list has no scalar form, so it is emitted as an array. The class file stores no component type for an empty array (it lives in the annotation's declaration, which the structural reader never loads), so on read the component `valueType` is the sentinel `java.lang.Object`. The bytecode round trip stays exact because `valueType` is never emitted for an empty array.

### BYTECODE-ANNOTATIONS-9 — The scalar versus one-element array loss is accepted because Java treats the two as equivalent
- **kind:** info
- **depends:** BYTECODE-ANNOTATIONS-7

Java treats `@Foo(x)` and `@Foo({x})` as equivalent when the element is array-typed (a single value is auto-wrapped), so the difference is byte-level only, never semantic.

### BYTECODE-ANNOTATIONS-10 — Model equality after a round trip excludes the component type of a typed empty array
- **kind:** info
- **depends:** BYTECODE-ANNOTATIONS-8

A hand-built model with a typed empty array does not compare equal after `write` then `read`, because of the sentinel. Apart from that single carve-out the structural oracle for annotations is model equality, which the lossy shape satisfies by construction in both directions.

### BYTECODE-ANNOTATIONS-11 — The read model carries the annotations of constructor parameters, of both retentions
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-1

A constructor parameter of a plain class or a record carries the runtime-visible and class-retention annotations the class file holds for it, as a method parameter does (BYTECODE-ANNOTATIONS-1), and an existing constructor that is written back has each of them exactly once. No annotation lands on another parameter than the one it was written on: where a parameter-annotation attribute lists fewer parameters than the descriptor has, as the compiler writes it for the constructor of an inner class, an enum or a local class that captures a variable, no parameter of the read model gets an annotation from that attribute, and a written plain-class constructor still keeps it.
