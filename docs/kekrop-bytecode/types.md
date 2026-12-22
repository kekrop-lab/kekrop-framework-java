### BYTECODE-TYPES-1 — TypeMapper converts a KekropType to and from descriptors and internal names
- **kind:** req
- **depends:** BYTECODE-FACADE-1

`KekropSimpleType` maps to the primitive descriptors `Z B C D F I J S` and `V` for void. `KekropComplexType` without arguments maps to `Lcom/example/Foo;` (descriptor) or `com/example/Foo` (internal name), converting dotted and slash forms. `KekropArrayType` maps to `[` plus the component descriptor, nesting giving repeated `[`.

### BYTECODE-TYPES-2 — Syntactically invalid type input fails with BytecodeException
- **kind:** req
- **depends:** BYTECODE-TYPES-1

`TypeMapper.fromDescriptor` and `fromInternalName` throw `BytecodeException` on an unknown primitive character, a reference descriptor missing its trailing `;`, or blank or empty input. The failure surfaces through the facade as the one contracted exception rather than a stray `IllegalArgumentException`.

### BYTECODE-TYPES-3 — Generic type information lives only in the Signature layer, never in a descriptor
- **kind:** info
- **depends:** BYTECODE-TYPES-1, BYTECODE-GENERICS-1

`KekropComplexType.getArgumentList()`, `KekropTypeVariable` and `KekropWildcardType` map to the generic `Signature` attribute only; the plain descriptor is the erased form. Generic signatures are covered by BYTECODE-GENERICS-1.

### BYTECODE-TYPES-4 — Type annotations on a KekropType are not mapped
- **kind:** info
- **depends:** BYTECODE-TYPES-1, BYTECODE-PROBES-3, BYTECODE-GAPS-2

`KekropType.getAnnotationMap()` would correspond to JSR-308 type annotations (the type-annotation attributes with their `TypeAnnotation.TypePathComponent` paths). The translator does not map them; this is consistent with `AnnotationProbe` excluding type-use annotations (BYTECODE-PROBES-3). Known limit: a regenerated member, a wrapper included, loses every annotation that the class file holds only as a type annotation, since a write does not carry that over (BYTECODE-GAPS-2): one inside a type (`List<@NotBlank String>`), and one whose only target is `TYPE_USE` on the type of a parameter, a result or a field (the style of JSpecify).
