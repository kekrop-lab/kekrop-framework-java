### BYTECODE-FIELDS-1 — A class field maps to a field with its name, type, modifiers and annotations
- **kind:** req
- **depends:** BYTECODE-MODIFIERS-2, BYTECODE-GENERICS-6, BYTECODE-ANNOTATIONS-1, BYTECODE-RECORDS-4, BYTECODE-ENUMS-6

`KekropClassField` maps to a field of the class file: `getName()` to the field name, `getType()` to the descriptor (plus a `Signature` attribute when generic, BYTECODE-GENERICS-6), the modifier list to the access flags (decoded in `AccessContext.FIELD`), and the annotation map to the field's annotation attributes (BYTECODE-ANNOTATIONS-1). Read walks each `FieldModel` of the parsed `ClassModel` and its attributes; write goes through `FieldEmitter`.
Written fields come from `KekropPlainClass` and, for its `static` fields only, `KekropRecord` (BYTECODE-RECORDS-4); an enum or interface carrying fields is refused on write (BYTECODE-ENUMS-6).

### BYTECODE-FIELDS-2 — A static final compile-time constant is read from the ConstantValue attribute into a literal chosen by the field descriptor
- **kind:** req

A `ConstantValueAttribute` of the `FieldModel` is decoded and set as `initialValue`. All int-shaped constants are stored as an integer constant; the literal is picked by the field descriptor: `Z` to `BooleanLiteral` (`0`/`1` to `false`/`true`), `C` to `CharLiteral`, `B`/`S`/`I` to `IntLiteral`, `J`/`F`/`D` to the `Long`/`Float`/`Double` literal, `Ljava/lang/String;` to `StringLiteral`.

### BYTECODE-FIELDS-3 — A ConstantValue is written only for a static final field whose initial value is a supported literal
- **kind:** req

`FieldEmitter` unwraps the literal back to the constant handed to the Class-File API (`boolean` to `Integer` `0`/`1`, `char` to `Integer`, otherwise the primitive or `String`). Any other case (a `NullExpression`, a non-`static` or non-`final` field, a general expression) passes `null` as `value`. The write side never constant-folds.

### BYTECODE-FIELDS-5 — byte and short constants map to IntLiteral in both directions
- **kind:** req
- **depends:** BYTECODE-FIELDS-2

The model has no dedicated `Byte` or `Short` literal; the byte-ness or short-ness is carried by the field type.

### BYTECODE-FIELDS-6 — A field without a ConstantValue reads with a NullExpression initial value
- **kind:** req
- **depends:** BYTECODE-FIELDS-2, BYTECODE-OPACITY-1

A general (non-constant) field initializer lives in a method body (`<clinit>`/`<init>`), which is opaque (BYTECODE-OPACITY-1), so it is out of scope: for a read-in field without a `ConstantValue` the `initialValue` is `NullExpression`.

### BYTECODE-FIELDS-9 — FieldModelVisitor carries the raw access bitset and the erased type next to the decoded modifiers
- **kind:** info
- **depends:** BYTECODE-FIELDS-1, BYTECODE-ENUMS-3, BYTECODE-RECORDS-3

It exposes `isEnumConstant()`, `isSynthetic()`, `isStatic()`, `isPrivateFinal()` and `getErasedType()` (the type before any later generic-signature override), so a host can read the discriminating bits directly. The enum read path (BYTECODE-ENUMS-3) and the record field split (BYTECODE-RECORDS-3) use them; `ModifierMapper` is left untouched.
