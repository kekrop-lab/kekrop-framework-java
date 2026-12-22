### MODEL-SEALING-1 — A sealed collection throws on mutation, so a downcast of a published view cannot mutate a model
- **kind:** req

Post-instantiation immutability is enforced by `seal()` on the collection the model actually stores. A sealed `Kekrop*List` / `Kekrop*Map` throws `UnsupportedOperationException` on mutation; this closes the hole where a caller downcasts a published `ReadOnly*` view back to its mutable type. The transition is one-way.

### MODEL-SEALING-2 — A built model is strictly read-only
- **kind:** req
- **depends:** MODEL-SEALING-1

All model classes are strictly ReadOnly after instantiation: once built, a model object's state stays immutable and consistent.

### MODEL-SEALING-3 — Store-directly models are sealed by their builder's build
- **kind:** info
- **depends:** MODEL-SEALING-1

The majority of models (methods, fields, class, most expressions and statements) keep the passed collection as-is in the constructor. Their owning `build()` therefore takes the defensive copy, `seal()`s it into a local and passes that local (mirror `KekropPlainClassBuilder.build()`).

### MODEL-SEALING-4 — Copy-internally models seal inside their constructor
- **kind:** info
- **depends:** MODEL-SEALING-1

Models whose constructor re-copies via `copyOf` seal inside that constructor, where the stored instance is born. `KekropType` subclasses get their annotation map sealed by the super constructor.

### MODEL-SEALING-5 — The set of copy-internally models is found by grep, never by a hand-kept list
- **kind:** info
- **depends:** MODEL-SEALING-4

Rule: grep the non-builder model files for `\.copyOf(` in field assignments (including the ternary `? empty() : X.copyOf(...)` form); the result is the authoritative set.

### MODEL-SEALING-6 — A generic sealed helper is allowed
- **kind:** info

A generic `<C> C sealed(C)` helper is permitted. The local-variable seal pattern also stays acceptable where it reads more clearly.

### MODEL-SEALING-7 — Every collection-owning model node seals its published collections
- **kind:** req
- **depends:** MODEL-SEALING-1

Every builder or model owning a `Kekrop*List` / `Kekrop*Map` must seal the stored copy: downcasting a published collection and mutating it must throw. The published collections of every collection-owning node are sealed.
