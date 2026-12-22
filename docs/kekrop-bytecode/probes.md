### BYTECODE-PROBES-1 — AnnotationProbe returns the fully qualified names of every declaration annotation in a class without building the model
- **kind:** req
- **depends:** BYTECODE-FACADE-1

`annotationNames(byte[])` returns the dotted fully qualified names of every annotation found at class, field, method, parameter and record-component level, both runtime-visible and runtime-invisible, as a flat set (empty when there are none). It reads no instruction stream into the result, but parses each method with its body, so a class with a corrupt method body fails with a `BytecodeException`; the engine matches by name and decides whether to take the whole class.

### BYTECODE-PROBES-2 — A record-component declaration annotation is collected by AnnotationProbe
- **kind:** req
- **depends:** BYTECODE-PROBES-1

The probe also reads the annotation attributes of each `RecordComponentInfo`, so a record component's declaration annotations are part of the set: a record component is a declaration site, so the "found anywhere" promise holds literally for it.

### BYTECODE-PROBES-3 — A type-use annotation is not collected by AnnotationProbe
- **kind:** req
- **depends:** BYTECODE-PROBES-1

JSR-308 type annotations (the `RuntimeVisibleTypeAnnotations` and `RuntimeInvisibleTypeAnnotations` attributes) are deliberately not collected: a type-use annotation is a type-context annotation, not a declaration.

### BYTECODE-PROBES-4 — AnnotationProbe reports names only, not annotation locations
- **kind:** info
- **depends:** BYTECODE-PROBES-1

A flat name set is sufficient for selecting a class; the probe reports no annotation locations.

### BYTECODE-PROBES-5 — DeclaredMethodProbe returns each declared method's name, raw descriptor and access flags verbatim, in declaration order
- **kind:** req
- **depends:** BYTECODE-FACADE-1

`declaredMethods(byte[])` returns a `DeclaredMethod` per method the class declares directly, in classfile declaration order, taken verbatim from each `MethodModel` (name, descriptor string, access flags) of the lazily parsed `ClassModel`, without building the model. It never reads the `Signature` attribute: the descriptor is returned exactly as the compiler wrote it, erased even for a generic method, and is never transformed, decoded or re-derived. Overloads are returned separately; a class with no declared methods yields an empty list.

### BYTECODE-PROBES-6 — DeclaredMethodProbe excludes constructors and static initializers
- **kind:** req
- **depends:** BYTECODE-PROBES-5

`<init>` and `<clinit>` are not returned. The probe returns exactly the declared methods callable by name and nothing else is silently dropped.

### BYTECODE-PROBES-9 — A probe reports the annotations of each concrete member of an interface, an enum or an annotation type without building the model
- **kind:** req
- **depends:** BYTECODE-PROBES-1, BYTECODE-OPACITY-4, BYTECODE-FACADE-1, BYTECODE-BRIDGES-1

For an interface, an enum or an annotation type, the probe returns each concrete method and constructor (no `ACC_ABSTRACT` flag; `<clinit>` is not a member that can carry an annotation and is not returned; a compiler-generated bridge method, `ACC_BRIDGE`, is not returned either, as in BYTECODE-BRIDGES-1: the compiler copies the real method's annotations onto its bridge, so reporting it would name the bridge instead of the user's member) with its name and the dotted fully qualified names of the annotations on the member itself, both runtime-visible and runtime-invisible. These are exactly the members the model reader skips (BYTECODE-OPACITY-4). Parameter and type-use annotations are not collected. For any other class kind, and for a type with no concrete member, the result is empty. It decodes no instruction, debug info or frame, but it frames the `Code` of each reported member, so a malformed input, a corrupt body of a reported member included, fails with `BytecodeException`.

### BYTECODE-PROBES-8 — Constructors are excluded because no call site targets them by name
- **kind:** info
- **depends:** BYTECODE-PROBES-6

The motivating consumer resolves an external call by matching a candidate's declared name; neither a constructor nor a static initializer is a name a call site targets. A constructor invocation is a distinct JVM shape (`invokespecial` on a freshly allocated, uninitialized object) that would need its own contract if a consumer ever needed it; the probe does not fold it in silently.

### BYTECODE-PROBES-10 — RepeatableProbe returns the name of the container class in an annotation type's @Repeatable without building the model
- **kind:** req
- **depends:** BYTECODE-FACADE-1

`containerName(byte[])` returns the dotted fully qualified (binary) name of the class named by `@java.lang.annotation.Repeatable` on the class itself, and nothing for a class without it, a class that is not an annotation type included. It builds no model, loads no class and does not judge visibility, so a non-public annotation type is answered like a public one. Malformed input fails with `BytecodeException`.
