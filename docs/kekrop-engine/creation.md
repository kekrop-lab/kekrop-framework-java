### ENGINE-CREATION-1 — A handler creates a brand-new plain class through Context.createClass
- **kind:** info

`Context.createClass` returns the builder of a brand-new plain class. The API is deliberately narrow: it makes a plain class and nothing else, and an interface, enum or record factory is added only when a caller needs one, rather than a wide `createClass(qName, kind)` with a wildcard return the handler must cast.

### ENGINE-CREATION-2 — A created class is registered already changed with a qName-derived write target
- **kind:** req
- **depends:** ENGINE-CREATION-1

`createClass` registers an entry that is already changed, with no edit call, and appears in `changedEntries()` at once. Its write target is `classesDir/<qName with dots as separators>.class`.

### ENGINE-CREATION-3 — A created class is written to disk, and one that is declared as nested joins that nest
- **kind:** req
- **depends:** ENGINE-CREATION-2, BYTECODE-NESTING-5, MAVEN-PLUGIN-PRISTINE-2

A class created by a handler is written at the end of the run as valid, executable bytecode, its package folder made on demand. Existing classes are overwritten in place.
A created class that declares a declaring class, or that a changed class lists as nested, joins that class's nest: its `NestHost` names the nest's top-level class, whose `NestMembers` lists it (BYTECODE-NESTING-5). The declaring class, the created class and any class that names it hold agreeing `InnerClasses` entries, so `getSimpleName()` and `getDeclaringClass()` answer; their flags are its modifiers. A file no handler changed gains these entries in the same run, whatever its kind, and keeps every other member and body; one the run cannot write fails the build, naming it.
A later run starts from the compiler's bytes (MAVEN-PLUGIN-PRISTINE-2), so a generated class no host lists is unused.

### ENGINE-CREATION-4 — A created entry is written with null original bytes so every body is generated
- **kind:** info
- **depends:** ENGINE-CREATION-2, BYTECODE-FACADE-7, BYTECODE-OPACITY-6

A from-scratch class has no opaque body to copy verbatim, so the entry carries no original bytes, and the `$` of a nested name in its qualified name is preserved in the derived path as for a neighbor. The `Entry` model and `originalBytes` fields are `@Nullable`, with a dedicated `Entry.created(builder, source)` factory; entered and neighbor entries keep their non-null backing. Write-back passes no original bytes to the `kekrop-bytecode` write, so every body is generated from the model AST.

### ENGINE-CREATION-5 — A created class is public by default
- **kind:** info
- **depends:** ENGINE-CREATION-1

`createClass` seeds the new class with `AccessLevel.PUBLIC`, so it can be loaded and invoked across packages; a package-private class denies even reflective access to its public members. A handler may narrow the access on the returned builder. The default is stated in the `Context.createClass` Javadoc.

### ENGINE-CREATION-6 — createClass rejects a name already registered or already compiled on disk
- **kind:** req
- **depends:** ENGINE-CREATION-1, ENGINE-MANIFEST-3

`createClass` throws `EngineException` naming the qualified name when the name is already registered this run (entered or already created) and when a compiled `.class` already exists at the name-derived path under the compiled-output folder, so creating it would overwrite an existing class. A path the generated-output manifest recognizes as this engine's own prior output is the one exception (ENGINE-MANIFEST-3).

### ENGINE-CREATION-7 — The collision checks are order-independent and run before any state changes
- **kind:** info
- **depends:** ENGINE-CREATION-6

The single entries map is the one registry for entered, neighbor-loaded and created classes, so one `containsKey` covers all of them. The on-disk check closes the silent-overwrite hole where a handler creates a name matching a real but not-yet-walked class, which the interleaved folder walk and handler run would otherwise miss. Both checks run before any builder is built or entry registered, so a rejection leaves the world untouched.

### ENGINE-CREATION-8 — A handler cannot rename or delete a class
- **kind:** info

Changing a class's qualified name or deleting it would orphan or duplicate `.class` files, and the framework model is additive editing, so a handler creates and edits classes but never renames or deletes them.
