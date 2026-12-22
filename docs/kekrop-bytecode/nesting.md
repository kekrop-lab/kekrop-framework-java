### BYTECODE-NESTING-1 — A nested class is its own class file, so a single read cannot build the full nested model
- **kind:** info

In bytecode the outer file only references a nested class through `InnerClasses` and `NestMembers` entries (names and access). The model embeds the full nested `KekropClass` in `getNestedClassMap()` and back-links with `getDeclaringClass()`. From one outer `byte[]` the mapper can populate nested entries only shallowly; deep nested models are stitched by the engine on demand.

### BYTECODE-NESTING-2 — read builds one header-only stub per own declared nested class and takes no resolver
- **kind:** req
- **depends:** BYTECODE-NESTING-3, BYTECODE-HEADER-1

The declaring class (its source is BYTECODE-NESTING-3) becomes the `declaringClass` stub (qName only). `InnerClassInfo` entries of the `InnerClassesAttribute` whose outer is this class become a stub added via `withNestedClass` (the source choice is BYTECODE-NESTING-3). The facade signature is unchanged. A stub's concrete subtype follows the entry's access flags by the header selection order (BYTECODE-HEADER-1) and defaults to `KekropPlainClass`, because the qName-only equality makes the subtype non-load-bearing for the oracle.

### BYTECODE-NESTING-3 — Direct members come from InnerClasses filtered by outer name, the declaring class from the self entry and only then from NestHost
- **kind:** req
- **depends:** BYTECODE-NESTING-2

`InnerClasses` entries with `outerName == self` are the direct members; `NestMembers` is not used because it also lists deeper classes (`Outer$Inner$Deep` is a nestmate of `Outer` but a direct member of `Inner`).
`declaringClass` is the outer class of the self `InnerClasses` entry (`name == self`). `NestHost` is read only where no self entry names an outer class (anonymous, local): it names the top-level class of the nest, not the direct declaring class. So a class nested two or more levels deep, written back, answers `getDeclaringClass()` and `getSimpleName()` as the original does.
A referenced-only entry (`outerName != self` and `name != self`) is ignored.

### BYTECODE-NESTING-4 — Header-only stubs are model-equal to full nodes because KekropClass equality is by qualified name
- **kind:** info
- **depends:** BYTECODE-NESTING-2, MODEL-EQUALITY-7

`KekropClass.equals` is qName-only (MODEL-EQUALITY-7), so a stub with the correct qualified name is equal to a fully built node. The shallow round trip therefore satisfies model equality without the nested bytes ever being present.

### BYTECODE-NESTING-5 — write emits InnerClasses from the model and keeps the NestHost and NestMembers of the original bytes
- **kind:** req
- **depends:** BYTECODE-NESTING-2, BYTECODE-NESTING-6, ENGINE-CREATION-3

`write` emits an `InnerClasses` entry per declared member (outer: this class; inner name: after the last `$`) and a self entry for a declaring class (BYTECODE-NESTING-6).
An entry the original bytes also hold, the self entry too, keeps their flags, with only the modifiers a handler changed laid over them; a model that states none changes none. So `STATIC`, `PRIVATE`, `PROTECTED` and the interface, annotation or enum kind, which no class header shows, are never lost: `getModifiers()` and `isInterface()` answer as before.
With original bytes it keeps `NestHost` and `NestMembers`, less a direct member the model no longer declares; deeper, local and anonymous ones stay. A new direct nested class gets an `InnerClasses` entry and, in the nest host, a `NestMembers` one. A class with a host lists no members. Private access within a nest works both ways.
Without original bytes it writes neither nest attribute (ENGINE-CREATION-3). A `$` in a name makes no nesting; no class is renamed or deleted.

### BYTECODE-NESTING-6 — A write with original bytes keeps the InnerClasses entries the model does not describe and the EnclosingMethod of a local or anonymous class
- **kind:** req
- **depends:** BYTECODE-NESTING-3, BYTECODE-NESTING-5, BYTECODE-GAPS-2, ENGINE-RELOCATION-2

javac emits an `InnerClasses` entry per merely referenced inner class (JVMS 4.7.6). A write with original bytes carries those over, merged with the generated ones (BYTECODE-NESTING-5) without duplicates; the generated entry wins. An original entry naming this class or having it as outer is not carried, save the self entry without an outer class (anonymous, local), emitted as is.
`EnclosingMethod` is carried. After a build it names a method or constructor only if the enclosing class, as written, declares one of that name and descriptor; else that part is dropped and the enclosing class stays, even in a local class no handler changed. A wrapper keeps the source name (ENGINE-RELOCATION-2).
So `isLocalClass()`, `isAnonymousClass()`, `getEnclosingMethod()` and the generic types that name the method's variables answer as for the original.
