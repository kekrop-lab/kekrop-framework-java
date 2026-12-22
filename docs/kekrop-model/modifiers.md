### MODEL-MODIFIERS-1 — Each class-kind builder rejects modifiers that are illegal for its kind
- **kind:** req
- **depends:** MODEL-EXCEPTIONS-1

A plain class cannot be both `ABSTRACT` and `FINAL`. An interface must be `PUBLIC` and may carry only `ABSTRACT`, `STRICTFP`, `SEALED` and `NON_SEALED`. An annotation type must be `PUBLIC` and may carry only `ABSTRACT`. An enum cannot be `ABSTRACT` or `FINAL`, and its constructors must be `private`. A record is implicitly `FINAL`: the modifier is added when it was not set. A violation is rejected as an invalid structure when the node is built (MODEL-EXCEPTIONS-1).

### MODEL-MODIFIERS-2 — Sealing is coupled to the permitted-subclass list
- **kind:** req
- **depends:** MODEL-EXCEPTIONS-1, MODEL-MODIFIERS-1

A class carrying `SEALED` must list at least one permitted subclass, and a class with permitted subclasses must carry `SEALED`. `SEALED` excludes both `FINAL` and `NON_SEALED`, and an enum or an annotation type cannot be sealed. The interface builder accepts `SEALED` and `NON_SEALED`, so a sealed interface can be built (MODEL-MODIFIERS-1). A violation is rejected as an invalid structure when the node is built (MODEL-EXCEPTIONS-1).
