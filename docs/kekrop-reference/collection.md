### REFERENCE-COLLECTION-1 — An enum lands in the collection of every interface in its hierarchy that extends KekropReference
- **kind:** req

An enum implementing two such interfaces appears in both collections; `KekropReference` itself never names a collection.

### REFERENCE-COLLECTION-2 — An enum implementing a sub-interface lands in the sub-interface collection and in its parents
- **kind:** req
- **depends:** REFERENCE-COLLECTION-1

Superinterfaces of a registered interface count: an enum implementing `SpecialPermission extends Permission` is in both `SpecialPermission` and `Permission`, and `get(Permission.class, key)` finds it.

### REFERENCE-COLLECTION-3 — Enums from different modules that implement one interface are merged into one collection
- **kind:** req
- **depends:** REFERENCE-COLLECTION-1, REFERENCE-ORDERING-1, REFERENCE-HANDLER-ENDTOEND-1

The merge covers every registration visible to the class loader, whichever module generated it. Across separately built modules: REFERENCE-HANDLER-ENDTOEND-1.

### REFERENCE-COLLECTION-4 — A type nobody contributed to is an empty collection, not an error
- **kind:** req

`all` returns an empty list, `get` returns `null`, `contains` returns `false` and `page` returns a page with no items and `countTotal` 0.

### REFERENCE-COLLECTION-5 — The same enum class registered twice is one contributor, not a duplicate
- **kind:** req

Registering a class twice does not make its keys clash with themselves; the collection holds each constant once.
