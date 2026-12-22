### MODEL-BUILDERS-1 — Every model object has a builder and is created only through it
- **kind:** info
- **depends:** MODEL-BUILDERS-2, MODEL-COLLECTIONS-4

Every model object has a corresponding builder; end users cannot instantiate nodes directly. Mutation methods inside builders use the `with` prefix. Model constructors are `package-private`, and `protected` for abstract classes such as `KekropClass` (the tested part is MODEL-BUILDERS-2). Custom collection wrappers are the exception: they do not use the Builder pattern (MODEL-COLLECTIONS-4).

### MODEL-BUILDERS-2 — Model node constructors are never public
- **kind:** req
- **depends:** MODEL-BUILDERS-1

No constructor of a concrete model node is `public`, so a node cannot be instantiated outside its package; instantiation happens only through builders. Enforced by an architecture rule in the build.

### MODEL-BUILDERS-3 — Public builder mutators use the with prefix
- **kind:** req
- **depends:** MODEL-BUILDERS-1

Every public mutator of a `*Builder` is named `withXxx`. `build()`, `validate()` and getters are excepted. Enforced by an architecture rule in the build.

### MODEL-BUILDERS-4 — The annotation enum constant reference builder rejects an unset or invalid constant name
- **kind:** req

`KekropEnumConstantRefBuilder.build()` throws `KekropStructureException` when the enum type or the constant name was not set, and when the constant name is not a valid Java identifier ("Invalid enum constant name").

### MODEL-BUILDERS-5 — Adding a duplicate method to a class builder fails fast
- **kind:** req

`KekropClassBuilder.withMethod` throws `KekropDuplicateException` when a method with the same signature already exists in the class, and `KekropStructureException` when the method structure is invalid.

### MODEL-BUILDERS-6 — withoutMethod removes a method and fails fast when it is absent
- **kind:** req
- **depends:** MODEL-BUILDERS-5, MODEL-BUILDERS-3

`KekropClassBuilder.withoutMethod(M)` removes the method equal to the argument and keeps the rest. When no method in the class equals it, it throws `KekropStructureException`, symmetric with `withMethod` rejecting a duplicate. Copy-on-write is kept: the shared or sealed singleton list is never mutated, a freshly allocated list is published back to the field. The mutator is named `withoutMethod`, not `removeMethod`, because every public mutator carries the `with` prefix (MODEL-BUILDERS-3).

### MODEL-BUILDERS-7 — withoutMethod carries no provenance
- **kind:** info
- **depends:** MODEL-BUILDERS-6

The mutator is neutral and provenance-free: no relocation, opacity or bytecode concept, so the model-independent-of-bytecode invariant holds. All relocation memory lives in the engine. It exists so the engine relocation op can free a method's name for a delegation wrapper.

### MODEL-BUILDERS-8 — A builder rejects an identifier that is invalid under JLS §3.8
- **kind:** req
- **depends:** MODEL-BUILDERS-5

A builder given an identifier that is not valid under JLS §3.8 throws `KekropStructureException` instead of building the node. The shared check is `KekropIdentifierUtils.isValidIdentifier`. Duplicates are rejected with `KekropDuplicateException` (see MODEL-BUILDERS-5).

### MODEL-BUILDERS-9 — Builders aim to validate exhaustively against the JVM specification
- **kind:** info
- **depends:** MODEL-BUILDERS-8

Policy, not a guarantee: builders should carry exhaustive validation checks against the JVM specification before assembling a model, and throw an explicit, specific framework exception when an invalid structure is requested. Only the checks named in the `req` facts of this file are guaranteed.

### MODEL-BUILDERS-10 — A builder created from an existing node copies its content
- **kind:** info
- **depends:** MODEL-BUILDERS-1

The copy constructor of a builder takes the content of the given node. The plain-method builder is the exception to a full copy: it copies parameters, type parameters, throwables, body, modifiers, annotations and the owning class but neither the name nor the return type, so a caller that copies a method sets both explicitly.
