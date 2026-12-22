### MODEL-EQUALITY-1 — Collections with the same content are equal whatever their kind
- **kind:** req

`equals`/`hashCode` on `Kekrop*List` / `Kekrop*Map` are content-based and ignore the concrete collection kind, by design. Two collections holding the same elements in the same order (maps: the same entries) are equal regardless of which factory or subclass produced them.

### MODEL-EQUALITY-2 — The shared empty singleton equals an of or copyOf instance with the same content
- **kind:** req
- **depends:** MODEL-EQUALITY-1

The shared `empty()` singleton (`ImmutableKekrop*List`) and an `of()` / `copyOf()` instance are different runtime classes, yet compare equal. Builders rely on this same-kind `empty()` / `of()` equivalence pervasively.

### MODEL-EQUALITY-3 — Content-equal collections of unrelated logical kinds compare equal
- **kind:** req
- **depends:** MODEL-EQUALITY-1

By design, an empty `KekropMethodList` equals an empty `KekropExpressionList`. Equal-but-empty collections are treated as equal.

### MODEL-EQUALITY-4 — Collection equality has no kind discriminator
- **kind:** info
- **depends:** MODEL-EQUALITY-2

The system does not add a runtime-class or "kind" discriminator to collection `equals`/`hashCode`: a `getClass()` check would break MODEL-EQUALITY-2, which builders rely on.

### MODEL-EQUALITY-5 — Cross-kind collection equality cannot propagate between node types
- **kind:** info
- **depends:** MODEL-EQUALITY-3, MODEL-EQUALITY-7

Why it is safe: the `equals` of model nodes gates on `getClass() != o.getClass()` (`KekropType`, `KekropVariable`, `KekropClass`), so cross-kind collection equality cannot leak between different node types. Within a single node type a collection field is always one fixed kind by construction.

### MODEL-EQUALITY-7 — KekropClass equals by qName and KekropType also compares its annotations
- **kind:** req
- **depends:** MODEL-EQUALITY-1

Two `KekropClass` instances of the same runtime class with equal `qName` are equal and have the same hash code. `KekropType.equals` compares `qName` and the annotation map. This name-based identity is intentional. `KekropClass.equals` also returns `false` for an instance of another runtime class; `KekropType.equals` has the same runtime-class gate.

### MODEL-EQUALITY-8 — The other node types compare by their identifying content only
- **kind:** req
- **depends:** MODEL-EQUALITY-7

A complex type also compares its type-argument list, an array type its component type, a type variable the type parameter it references, a type parameter its bounds and a wildcard its bound kind and bound type. A module compares its name and descriptor only, not its annotations. A plain method compares its name and parameter list only and ignores the return type, so two methods differing only in the return type are equal.
