### BYTECODE-GENERICS-1 — A Signature attribute is authoritative for the generic shape, otherwise the erased path stands
- **kind:** req
- **depends:** BYTECODE-TYPES-3

Generics live only in the `Signature` attribute; the descriptor is the erased form (`List<String>` is `Ljava/util/List;`). A node with a `signature` is read with the rich `KekropType` (arguments, `KekropTypeVariable`, `KekropWildcardType`), one without keeps the erased shape.
A class, field, method or record component whose types a handler did not change is written with its original `Signature`, unchanged in meaning; a generated or changed one gets a `Signature` built from the model.
The model has no place for the type arguments of an outer level (`B<String>.C`, `Outer<T>.Inner`): a handler sees the nested class with the arguments of its own level only, and a built `Signature` is valid and omits the outer ones, never hanging them on the nested class.

### BYTECODE-GENERICS-2 — Class formal type parameters and generic supertypes round-trip for plain classes, interfaces and records
- **kind:** req
- **depends:** BYTECODE-GENERICS-1

Formal parameters with class and interface bounds (several parameters, `T extends A & B`), the generic superclass and generic interfaces, with type variables, wildcards and nested type arguments inside them. `withTypeParameter` exists on `KekropPlainClass` and `KekropInterface` (and `KekropRecord`); `KekropEnum` and `KekropAnnotationClass` are not generic in Java and carry no formal type parameters.
The reusable pair is `SignatureModelReader` (read) and `SignatureEmitter` (write).

### BYTECODE-GENERICS-3 — Type-variable scope resolution is two-phase on read
- **kind:** req
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-12

The parsed `Signature` tree names a use of `T` only by its identifier, while `KekropTypeVariable` references a `KekropTypeParameter`. Phase 1 records the type-parameter names of the class and, in a method signature, of the method; phase 2 parses bounds and supertypes against them, since a bound may forward- or self-reference. A name both declare means the innermost one, the method's. A name neither declares belongs to an enclosing class or method when the class file marks the class as a member, local or anonymous class (its own `InnerClasses` entry): it reads as a type variable of that name in class, field, method and record-component signatures, and no enclosing class file is read. In a top-level class it is malformed input and throws `BytecodeException`, save in a constructor's signature (BYTECODE-GENERICS-12).

### BYTECODE-GENERICS-4 — A use-site type variable carries a name-only KekropTypeParameter, with bounds only at the declaration
- **kind:** req
- **depends:** BYTECODE-GENERICS-3

The placeholder created in phase 1, referenced by every `KekropTypeVariable` use, carries the name only. The bounds are attached to the declaration's `KekropTypeParameter` in `getTypeParameterList()`; a use compares by its name-only parameter. This matches Java's identity of a type variable (by declaration) and keeps the model finite. A variable of an enclosing class or method is a use that no type-parameter list of the class or of the member declares: a handler sees its name, and its bound is unknown, not `java.lang.Object`.

### BYTECODE-GENERICS-5 — Full bounds at every use would make self-bounded parameters recurse
- **kind:** info
- **depends:** BYTECODE-GENERICS-4

`KekropTypeVariable.equals` compares the whole `KekropTypeParameter` including `bounds`; carrying full bounds at each use would make `<T extends Comparable<T>>` self-referential and risk infinite construction and `equals` recursion. Consequence for hand-built fixtures: a `KekropTypeVariable` used inside a bound or supertype must be built from a name-only `KekropTypeParameter`, or model equality after a round trip does not hold.

### BYTECODE-GENERICS-6 — A generic field type resolves type variables against the class scope, then the enclosing declarations
- **kind:** req
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-3, BYTECODE-GENERICS-13

A field or record-component `Signature` is a single `FieldTypeSignature`; `class Box<T> { T value; }` gives signature `TT;`, and so does a field of `Box`'s inner class. `SignatureModelReader.readTypeSignature(signature, typeVariableNames)` takes the class scope, and a name outside it is read by BYTECODE-GENERICS-3; `FieldModelVisitor` defers the override to build time; on write the `Signature` is the original or a built one (BYTECODE-GENERICS-1) and `FieldEmitter` writes the descriptor (BYTECODE-GENERICS-13).

### BYTECODE-GENERICS-7 — A generic method signature adds the method's own type parameters over the class scope
- **kind:** req
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-3, BYTECODE-GENERICS-13

A `MethodSignature` is `[<formals>] (params) Result ^throws*`, read with `readMethodSignature(signature, classTypeVariableNames)`. The scope is the method's own formals over the class's type-parameter names, over the variables of enclosing declarations (BYTECODE-GENERICS-3), names first, then bounds and types; a formal hides a variable of the same name, and its bound may name an enclosing one. For example `interface Box<T> { <R> R map(R r, T t); }`. `MethodEmitter` writes the descriptor (BYTECODE-GENERICS-13) and the original or a built `Signature` (BYTECODE-GENERICS-1). Carrier: `KekropPlainMethod`.

### BYTECODE-GENERICS-8 — A generic throws clause survives only where the original Signature is kept
- **kind:** info
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-7

The only generic `throws` form is a type variable (`^TX;`), but `KekropThrowable` carries only a `KekropComplexType`, so it is a model gap: a built `Signature` omits it, and a kept one carries it (BYTECODE-GENERICS-1). A method throwing a concrete exception keeps it in `exceptions[]` (erased, omitted from a built signature). `readMethodSignature` still captures `throwsTypes` for contract fidelity, but the caller binds `throws` from `exceptions[]`.

### BYTECODE-GENERICS-9 — An annotation element may carry a generic Class return, resolved against an empty scope
- **kind:** req
- **depends:** BYTECODE-GENERICS-7

The only generic shapes of a `KekropAnnotationMethod` are a `Class<...>` return with a wildcard bound and arrays of it (`Class<? extends Number> value()`, `Class<?>[] tags()`). An annotation type cannot be generic (JLS §9.6) and an element declares no type parameters, so the return signature has no type variables and resolves straight from the element's `MethodSignature` (no deferred scope). The element's `Signature` is a method signature `()Result`, not a bare field-type signature; a field-type string would make the class file malformed.

### BYTECODE-GENERICS-11 — Array component generics are visible to model equality
- **kind:** info
- **depends:** BYTECODE-GENERICS-6, MODEL-EQUALITY-8

`KekropArrayType` compares by component rather than by name (MODEL-EQUALITY-8), so `List<String>[]` does not equal `List[]` and the structural oracle sees array-component generics.

### BYTECODE-GENERICS-12 — The read model carries the generic parameter types of a constructor from its Signature
- **kind:** req
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-3, BYTECODE-GENERICS-13

A constructor parameter of a read plain class or record has the generic type the `Signature` gives it, as a method parameter does. It keeps the erased type where there is no signature; where the signature lists fewer parameters than the descriptor, as javac 25 writes it for the constructor of an inner class with a generic parameter, of an enum and of a local class that captures a variable; and where the type names a type variable the class does not declare, the constructor's own or an enclosing declaration's included. Whoever builds a descriptor or matches a constructor from the model uses the erased types (BYTECODE-GENERICS-13), so a constructor that is written back keeps its descriptor, `Signature` and body.

### BYTECODE-GENERICS-13 — A member typed by a type variable keeps its descriptor and body on write-back
- **kind:** req
- **depends:** BYTECODE-GENERICS-1, BYTECODE-GENERICS-4

A descriptor derived from the model erases a type variable of the class or of the method to its first bound, through a bound that is itself a variable, and to `java.lang.Object` where it declares none; an array of one erases to the array of that erasure. So a member typed by such a variable keeps its descriptor on write-back, and a method keeps its body. A variable of an enclosing declaration (BYTECODE-GENERICS-4), used directly, as an array component or as a bound, is never erased from a guess: a member read from the class keeps the descriptor it had there, in its declaration and in every access to it, and its signature names the same variable. Where there is no such descriptor, as for a member a handler added, the write fails with a `BytecodeException` naming the class and the member.
