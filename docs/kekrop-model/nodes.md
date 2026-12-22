### MODEL-NODES-1 — The model represents the Java constructs a class file can carry
- **kind:** info

The model represents the five class kinds (plain class, interface, enum, annotation type, record); their members (fields, methods, constructors, static and instance initializers, nested classes, type parameters, record components, enum constants with their annotations, arguments and optional body); the type kinds (simple, complex, array, type variable, wildcard) and type arguments; annotations with their parameters; the module descriptor; and the `throws` list. Every node is created through a builder and is immutable once built.

### MODEL-NODES-2 — The model has a fixed set of statement and expression nodes and no lambda node
- **kind:** info
- **depends:** MODEL-LAMBDA-1

Statement nodes: block, if, while, do-while, for, enhanced for, switch, try, throw, return, break, continue, labeled, synchronized, assert, yield, variable statements, the `this` / `super` constructor invocations, the empty statement and the opaque `UnparsedStatement`. Expression nodes: literals (boolean, char, class, double, enum, float, int, long, null, string), unary and binary operations, assignment, cast, conditional, `instanceof`, switch expression, `new`, new array, array access, field access, method invocation (declared and external), method reference, local-variable and method-parameter references, `this`, `super` and static class references. A construct without a node has no model representation; a lambda is such a construct (MODEL-LAMBDA-1).

### MODEL-NODES-3 — An enum constant carries an annotation map of the same type and semantics as a field's
- **kind:** req
- **depends:** MODEL-NODES-1, MODEL-SEALING-2

`KekropEnumConstant` holds an annotation map of the same type as the one `KekropField` holds. The map is set through the constant's builder, is exposed read-only, and is frozen by `seal()` like every other node, so a mutation attempt on the sealed map throws `UnsupportedOperationException`. A constant built without annotations has an empty map. Wherever the model defines equality, copying or printing of nodes, the constant's annotations take part the same way a field's do.

### MODEL-NODES-4 — An enum constant has identity equality, and the enum it belongs to is compared by its qualified name
- **kind:** info
- **depends:** MODEL-NODES-3, MODEL-EQUALITY-7

`KekropEnumConstant` defines no `equals`, `hashCode` or `toString`: two constants are equal only when they are the same instance, whatever their name and annotations. The constants therefore never take part in model equality, because the enum that holds them is compared by its qualified name (MODEL-EQUALITY-7). A caller that has to tell two constants apart compares the name, and the annotations through the annotation map.
