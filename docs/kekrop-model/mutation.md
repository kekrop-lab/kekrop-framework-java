### MODEL-MUTATION-1 — KekropClassBuilder records whether any mutator was called
- **kind:** info

`KekropClassBuilder<T, M, B>` has a private `boolean mutated` field, a `protected final void markMutated()` called as the first statement of every mutator across the whole class-builder hierarchy, and a public `boolean isMutated()` reader.

### MODEL-MUTATION-2 — Every mutator of the class builder base flips isMutated
- **kind:** req
- **depends:** MODEL-MUTATION-1

On a builder that was not mutated, calling any of `withQName`, `withAccessLevel`, `withModifier`, `withMethod`, `withoutMethod`, `withAnnotation`, `withDeclaringClass`, `withNestedClass`, `withModule` or `withPermittedSubclass(KekropComplexType)` makes `isMutated()` return `true`.

### MODEL-MUTATION-3 — Every mutator of the plain class builder flips isMutated
- **kind:** req
- **depends:** MODEL-MUTATION-1

On `KekropPlainClassBuilder`, `withField`, `withConstructor`, `withStaticInitializer`, `withInstanceInitializer`, `withTypeParameter`, `withSuperClass` and `withInterface` each make `isMutated()` return `true`.

### MODEL-MUTATION-4 — Every mutator of the enum and interface builders flips isMutated
- **kind:** req
- **depends:** MODEL-MUTATION-1

On `KekropEnumBuilder`: `withField`, `withConstructor`, `withEnumConstant`, `withInterface`, `withStaticInitializer`, `withInstanceInitializer`. On `KekropInterfaceBuilder`: `withTypeParameter`, `withInterface`, `withField`. Each makes `isMutated()` return `true`.

### MODEL-MUTATION-5 — Every mutator of the record builder flips isMutated
- **kind:** req
- **depends:** MODEL-MUTATION-1, MODEL-RECORDS-2

On `KekropRecordBuilder`, `withRecordComponent`, `withInterface`, `withConstructor`, `withStaticInitializer`, `withStaticField` and `withTypeParameter` each make `isMutated()` return `true`.

### MODEL-MUTATION-6 — Two mutators flip the flag by delegation
- **kind:** req
- **depends:** MODEL-MUTATION-1

`withPermittedSubclass(String)` calls the `KekropComplexType` overload, and `KekropAnnotationClassBuilder.withParameter` calls the inherited `withMethod`. Neither calls `markMutated()` itself, and both end up mutated.

### MODEL-MUTATION-7 — Constructing a builder, even from an existing model, is not a mutation
- **kind:** req
- **depends:** MODEL-MUTATION-1, ENGINE-TRACKING-8

The no-arg constructor, the qName-`String` constructor and the copy constructor from an existing `KekropClass` leave `isMutated()` `false`. `build()` and `validate()` never set it either. Building a builder around a model read from bytecode (every `Entry.edit()` in `kekrop-engine` does, ENGINE-TRACKING-8) is not a mutation; marking it would report every merely opened class as changed.

### MODEL-MUTATION-8 — getMutableModifierList is the one internal mutation left uninstrumented
- **kind:** info
- **depends:** MODEL-MUTATION-7

`getMutableModifierList()` is used only by `KekropRecordBuilder.build()` to add the implicit `FINAL` modifier. It is called exclusively from inside `build()` and is deliberately uninstrumented, for the same reason as MODEL-MUTATION-7.

### MODEL-MUTATION-9 — A mutator call with an unchanged value still marks the builder mutated
- **kind:** req
- **depends:** MODEL-MUTATION-1, ENGINE-TRACKING-9

The flag means "a mutator was called", not "the value changed": calling a mutator with the value a field already held still marks the builder mutated. There is no value-level dirty check (ENGINE-TRACKING-9).

### MODEL-MUTATION-11 — Only the engine reads the mutation flag
- **kind:** info
- **depends:** MODEL-MUTATION-1, ENGINE-TRACKING-8

Consumer: `kekrop-engine`'s `ClassWorld.Entry.changed()` reads `isMutated()` (ENGINE-TRACKING-8). No other module reads this flag.
