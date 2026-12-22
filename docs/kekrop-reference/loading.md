### REFERENCE-LOADING-1 — The collections are built lazily on first access, exactly once, reading key() once per constant
- **kind:** req
- **depends:** REFERENCE-MODULE-2

The first call of any `References` method (or `KekropReferenceModule.init`, REFERENCE-MODULE-2) builds every collection from the registrations; concurrent first accesses build them once, so `key()` runs once per constant in total. Once built, the catalog is immutable.

### REFERENCE-LOADING-2 — Once runs its supplier exactly once under contention and every thread sees the same value
- **kind:** req
- **depends:** REFERENCE-LOADING-1

Many threads racing on the first `get` run the supplier once; a successful value is never recomputed.

### REFERENCE-LOADING-3 — A failing load rethrows its own exception on every access
- **kind:** req
- **depends:** REFERENCE-LOADING-2

A failing supplier is not cached: every later access runs it again and raises its own exception with its own message, never a secondary `NoClassDefFoundError` or `ExceptionInInitializerError`. For `References` this means a duplicate key fails every later `get`, `all` and `page` the same way, never degrading into a partial collection.

### REFERENCE-LOADING-5 — The lazy load does not use the class-initialization holder idiom
- **kind:** info
- **depends:** REFERENCE-LOADING-3

`References` loads its collections through `Once`, never through a class-initialization holder: a failed static initializer would surface as `ExceptionInInitializerError` once and as `NoClassDefFoundError` on every later access, hiding the real cause.

### REFERENCE-LOADING-6 — Registrations are discovered through the class loader that loaded References
- **kind:** req
- **depends:** ENGINE-DISCOVERY-1

`ServiceLoader.load(ReferenceRegistration.class, References.class.getClassLoader())`, not the context or system loader, so a copy of the classes loaded by another loader sees only its own registrations. The registrations are generated into the application's own artifacts, on the same class path as the framework jars.

### REFERENCE-LOADING-7 — There is no reload API: once built, the collections never change
- **kind:** info

The data is build-time-known enum constants, so a reload would have nothing to reload.

### REFERENCE-LOADING-8 — There is no mutable or registrable global registry, and arbitrary sources are out of scope
- **kind:** info

Static access is acceptable precisely because the data is build-time-known enum constants, so there is no mutable global state. Arbitrary sources (files, database-backed caches) are out of scope.
