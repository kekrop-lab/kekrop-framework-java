### ENUM-CODE-CONTRACT-1 — The code of an enum constant is its @Code value, or its Java name when it has no @Code
- **kind:** info
- **depends:** ENUM-CODE-ANNOTATION-3

An enum without any `@Code` is therefore unchanged: every constant's code is its Java name.

### ENUM-CODE-CONTRACT-2 — Within one enum the codes must be distinct and non-blank
- **kind:** info
- **depends:** ENUM-CODE-CONTRACT-1

A blank code, or two constants with one code, is an error. That includes a `@Code` value equal to the Java name of another, unannotated constant. The error belongs to the feature that reads the enum and is raised at build time; the annotation itself checks nothing.

### ENUM-CODE-CONTRACT-3 — A code is matched exactly and the Java name of a constant with a different code is not accepted
- **kind:** info
- **depends:** ENUM-CODE-CONTRACT-1

Matching is case-sensitive. A constant whose code differs from its Java name is recognised only by its code, never by its Java name.

### ENUM-CODE-CONTRACT-4 — @Code on a field that is not an enum constant has no effect
- **kind:** info
- **depends:** ENUM-CODE-ANNOTATION-1

A reading feature ignores the annotation on any field that is not a constant of an enum.
