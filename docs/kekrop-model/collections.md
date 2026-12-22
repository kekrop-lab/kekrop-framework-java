### MODEL-COLLECTIONS-1 — The public model API exposes ReadOnly collections, never java.util List or Map
- **kind:** req

A model node's public getters return `ReadOnlyKekropList` / `ReadOnlyKekropMap` (or their specific subtypes), never `java.util.List` or `java.util.Map`. Enforced by an architecture rule in the build.

### MODEL-COLLECTIONS-2 — Mutation methods of collections stay inside the builder's internal state
- **kind:** info
- **depends:** MODEL-COLLECTIONS-1, MODEL-SEALING-1

`add`, `remove` and `put` are strictly isolated within the builder's internal state; the published model offers only the read-only view (see MODEL-SEALING-1 for what stops a downcast).

### MODEL-COLLECTIONS-3 — KekropList and KekropMap may hold arbitrary objects
- **kind:** info

Using `KekropList` and `KekropMap` to store arbitrary objects, not just model nodes, is a recommended project standard (the universal collection wrapper).

### MODEL-COLLECTIONS-4 — Collection wrappers do not use the Builder pattern
- **kind:** info
- **depends:** MODEL-COLLECTIONS-6, MODEL-BUILDERS-1

Custom collection wrappers are created through their `public static` factories (MODEL-COLLECTIONS-6), not through builders. This is the one exception to MODEL-BUILDERS-1.

### MODEL-COLLECTIONS-5 — The abstract collection bases have no static factories and no public constructors
- **kind:** req

Base collection classes (`KekropList`, `KekropMap`) are `abstract`, contain no static factory methods, and have `protected` or `package-private` constructors. Static factories on the base would clash under type erasure across the generic subtypes.

### MODEL-COLLECTIONS-6 — Every concrete collection provides empty, of and copyOf factories without suffixes
- **kind:** req

All concrete collections, AST-specific (`KekropExpressionList`) and general-purpose (`KekropGenericList`) alike, provide their own `public static` factory methods `empty()`, `of()` and `copyOf()`, with no suffixes.

### MODEL-COLLECTIONS-7 — Empty collections are a shared singleton
- **kind:** req

Model classes use one shared singleton for each empty collection instead of allocating new instances, and every ReadOnly collection interface provides a static `empty()` method. Builders initialise their collection fields with those shared singletons (for example `emptyXxxMap()`), which keeps builder getters and `build()` free of null checks.

### MODEL-COLLECTIONS-8 — A builder mutation never touches the shared empty singleton
- **kind:** req
- **depends:** MODEL-COLLECTIONS-7

Copy-on-write-initial: every builder mutation method (`withX`) first replaces a collection field that still points to the shared singleton with a new mutable instance, and only then adds data. Mutating one builder therefore never changes another builder's or model's empty collection.
