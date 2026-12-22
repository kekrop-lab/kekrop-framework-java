### ENUM-CODE-ANNOTATION-1 — @Code targets exactly fields, because an enum constant is a field
- **kind:** req
- **depends:** ENUM-CODE-STRUCTURE-1

`@Code` carries `@Target(ElementType.FIELD)` and no other target; an enum constant is a field of its enum class.

### ENUM-CODE-ANNOTATION-2 — @Code has RUNTIME retention so that reflective readers see it
- **kind:** req
- **depends:** ENUM-CODE-STRUCTURE-1

`@Code` is retained at runtime, not only in the class file: a reflective reader, such as the Jackson mapper of the web runtime that binds DTOs at runtime, must see it on the constant. The build reads it from the class file under either retention.

### ENUM-CODE-ANNOTATION-3 — @Code is documented and has one member, String value(), with no default
- **kind:** req
- **depends:** ENUM-CODE-STRUCTURE-1

`@Code` is `@Documented`. Its only member is `String value()` and it has no default, so every use states the code explicitly.

### ENUM-CODE-ANNOTATION-4 — @Code is not a @KekropTrigger
- **kind:** info
- **depends:** ENUM-CODE-STRUCTURE-1, ENUM-CODE-STRUCTURE-2

No codegen handler reacts to `@Code` on its own: a feature reads it where it meets an enum. The module therefore has no dependency on the trigger marker module.
