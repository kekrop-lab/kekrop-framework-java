### ENUM-CODE-STRUCTURE-1 — kekrop-enum-code is a runtime module under org.kekrop.enum_.code that holds exactly one type, @Code
- **kind:** info
- **depends:** FRAMEWORK-MODULES-11

Root package: `org.kekrop.enum_.code` (the trailing `_` because `enum` is a Java keyword); the module has no sub-package. Its only top-level type is the annotation `@Code`, which ships into the application.

### ENUM-CODE-STRUCTURE-2 — kekrop-enum-code has no dependency of compile or runtime scope
- **kind:** info
- **depends:** ENUM-CODE-STRUCTURE-1, FRAMEWORK-MODULES-11

Any consumer module can depend on it without pulling another artifact in: it depends on no `kekrop-*` module and on no third-party library at compile or runtime scope. A `provided` dependency on `org.jetbrains:annotations` and test-scope dependencies are allowed. This invariant is load-bearing; it is enforced by review of the module's `pom.xml` and by the dependency tree, not by a test.
