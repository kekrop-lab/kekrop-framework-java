### REFERENCE-HANDLER-GENERATION-1 — One registration class is generated per enum, named by appending $KekropReferenceRegistration to the enum's binary name
- **kind:** req
- **depends:** ENGINE-CREATION-1

For `org.x.Perm` the class is `org.x.Perm$KekropReferenceRegistration`, written beside the enum in its own package, so a package-private or nested enum's class literal stays legal.

### REFERENCE-HANDLER-GENERATION-2 — The generated class is public final, implements ReferenceRegistration directly, has a public no-argument constructor and returns the enum's class literal
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-1, REFERENCE-CONTRACT-6

`ServiceLoader` instantiates it, so it must be public, non-abstract and carry a public no-argument constructor; `enumClass()` returns the annotated enum's class literal. The class passes `ClassFile.verify`, loads and instantiates.

### REFERENCE-HANDLER-GENERATION-3 — A nested enum and a package-private enum both register and resolve their class literal
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-1

An enum with `$` in its binary name and an enum without public access each get a verified registration naming them, and `ServiceLoader` discovers both.

### REFERENCE-HANDLER-GENERATION-4 — enumClass() returns the raw Class so that no bridge method exists
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-2, REFERENCE-CONTRACT-6

The return type is the erasure `Class` of the SPI's `Class<? extends Enum<?>>`: the same descriptor, so the generated method implements the interface method directly and the class declares no bridge method.

### REFERENCE-HANDLER-GENERATION-5 — The annotated enum itself is never touched
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-1, FRAMEWORK-OPACITY-3, FRAMEWORK-OPACITY-1

The enum is referenced only by a class literal in the new class, so its class file is byte-identical after the run and the method-body opacity invariant is not involved at all (FRAMEWORK-OPACITY-1).

### REFERENCE-HANDLER-GENERATION-6 — The generated name is collision-free by construction
- **kind:** info
- **depends:** REFERENCE-HANDLER-GENERATION-1

Appending a `$` suffix to the enum's own binary name means two different enums can never map to the same generated class (the `kekrop-web-handler` dispatcher precedent).

### REFERENCE-HANDLER-GENERATION-7 — A class already existing under the generated name fails the build
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-1, ENGINE-CREATION-6, ENGINE-MANIFEST-3

A class already existing under the registration's name makes the build fail with `EngineException` (the `Context.createClass` rule, ENGINE-CREATION-6), except for the engine's own recorded output of a previous run (ENGINE-MANIFEST-3).

### REFERENCE-HANDLER-GENERATION-8 — The registration is built as model AST and lowered by the write-side compiler
- **kind:** info
- **depends:** REFERENCE-HANDLER-GENERATION-2

As every other handler-generated body is built, the registration is `public final class X$KekropReferenceRegistration implements ReferenceRegistration` with a constructor that only calls `super()` and the method `public Class enumClass()` returning the enum's class literal.
