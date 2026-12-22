### MODEL-CONSTRUCTORS-1 — A constructor calls a private helper, never an overridable method
- **kind:** info

A constructor in this module must not call a public or protected overridable method; the logic a constructor needs lives in a `private` helper.

### MODEL-CONSTRUCTORS-2 — The overridable-call ban prevents dispatch into a half-initialised subclass
- **kind:** info
- **depends:** MODEL-CONSTRUCTORS-1

The constructor of an abstract base runs before the subclass constructor, so an overridable call dispatches into a subclass whose own fields are still at their defaults. For example `KekropAnnotationMap.put` would execute from the base copy constructor before the subclass state exists. The ban is a correctness rule, not a style preference.

### MODEL-CONSTRUCTORS-3 — The module does not suppress this-escape
- **kind:** info
- **depends:** MODEL-CONSTRUCTORS-1

`@SuppressWarnings("this-escape")` is not used. `-Xlint:all` is this module's machine guard for the whole hazard class; a suppression disables it at that site permanently, so a later subclass override reading its own field would go unreported. The constructor is fixed instead of muting the compiler.

### MODEL-CONSTRUCTORS-5 — The KekropMap copy constructor does not dispatch to subclass put overrides
- **kind:** req
- **depends:** MODEL-CONSTRUCTORS-1

`KekropMap(ReadOnlyKekropMap)` copies through the private `putInternal`, not through an overridable `put`. This preserves behaviour: the only override adding behaviour is the duplicate check in `KekropAnnotationMap`, which cannot fire while copying (keys come from a `Map` and are unique by construction). The sibling `KekropMap(Map)` constructor copies the same way, so both copy paths are consistent.

### MODEL-CONSTRUCTORS-6 — A null key or value is rejected on insertion and while copying a map
- **kind:** req
- **depends:** MODEL-CONSTRUCTORS-5

A `KekropMap` throws `NullPointerException` for a null key or value, on insertion and while copying another map, so the `@NotNull` guarantee on `get()` / `values()` holds.
