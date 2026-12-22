### BYTECODE-ACCESS-1 — A field's owner is derived from the receiver and the current class, never stored
- **kind:** req
- **depends:** BYTECODE-OPERATORS-7, BYTECODE-GENERICS-13

`KekropField` carries no declaring class, so `FieldAccess.ownerInternalName` derives the owner: a `StaticClassReference` receiver resolves to the referenced class; a `this` receiver to the current class (carried by `LoweringContext`); `super.field` to the current class's superclass; an arbitrary receiver to the receiver's static type via `ExpressionTypes.descriptorOf`. A static field access without a `StaticClassReference` receiver stays fail-fast (BYTECODE-OPERATORS-7).
The type parameters of the generated class erase a field's type only for a field that class declares. Any other field takes the bounds its variable's own type parameter carries, `java.lang.Object` without one, never a bound of the generated class, also where the owner is unknown; a handler that accesses a bounded generic field of another class gives the variable that class's bounds.

### BYTECODE-ACCESS-3 — All per-body lowering state travels in one LoweringContext
- **kind:** info
- **depends:** BYTECODE-ACCESS-1, BYTECODE-CALLS-1, BYTECODE-CREATION-5

Field access is the first shape needing both the owner and the local-slot table at once, so the two were consolidated into one per-body `LoweringContext` (owner and the local-variable name to slot table, whose slots the builder hands out; alongside the `EnclosingMember`, the frame guard, the break and continue targets, the `finally` scopes and the instruction counter) rather than re-widening every emitter signature for each new piece of context. It also carries the resolvers (BYTECODE-CALLS-1, BYTECODE-CREATION-5).

### BYTECODE-ACCESS-4 — A method-parameter reference loads from the parameter's positional slot
- **kind:** req
- **depends:** BYTECODE-ACCESS-3

A `MethodParameterReferenceExpression` lets a handler-generated wrapper forward the method's own parameters; its slot is seeded positionally in the local-slot table.
