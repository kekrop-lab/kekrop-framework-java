### ENGINE-TRACKING-1 — A class is changed only when it was born changed or its builder was actually mutated
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-2, FRAMEWORK-TRACKING-3, FRAMEWORK-TRACKING-4

An entry is changed iff it was born changed (a created entry) or a builder exists for it and `KekropClassBuilder.isMutated()` is true. Requesting the builder through `editClass()`, `editNeighbor()` or `Entry.edit()` does not mark anything by itself; the first mutator call on the builder does. A created entry stays born changed with no mutation. `Context.relocateBodyToHelper` marks the class changed because it calls real mutators.

### ENGINE-TRACKING-2 — changedEntries lists exactly the changed entries in registration order
- **kind:** req
- **depends:** ENGINE-TRACKING-1, FRAMEWORK-TRACKING-6, ENGINE-CREATION-3, BYTECODE-NESTING-6, BYTECODE-NESTING-5

`ClassWorld.changedEntries()` returns the entries satisfying ENGINE-TRACKING-1 in registration order, which is the order they are written back in. An entered class, or a neighbor, that a handler merely read or whose builder it requested and declined is registered but absent from it, so it is never regenerated; its file changes only in the `NestMembers` and `InnerClasses` entries of a class added to its nest (ENGINE-CREATION-3) or in a dangling `EnclosingMethod` method part (BYTECODE-NESTING-6).
A modifier change of a member class reaches the `InnerClasses` entries for it in the other changed classes; a file the run does not regenerate keeps the old flags. Reflection reads the member's own entry, so it answers with the new ones.

### ENGINE-TRACKING-3 — Requests for the builder of one class return the same builder so edits accumulate
- **kind:** req
- **depends:** ENGINE-TRACKING-1, FRAMEWORK-ORDERING-12

`Entry.edit()` creates and memoizes the builder on first call and returns it on every later call, so two handlers on one class edit one builder and their edits stack.

### ENGINE-TRACKING-4 — currentClass returns the accumulated state of the class
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-12

Once a builder exists for the entry, `Context.currentClass()` returns a fresh snapshot of it, otherwise the untouched original model. So a later handler, ordered after an earlier one, observes the earlier handler's additions on the same class.

### ENGINE-TRACKING-5 — Reading the accumulated model neither creates a builder nor marks the class changed
- **kind:** req
- **depends:** ENGINE-TRACKING-4, FRAMEWORK-ORDERING-12

The read inspects the entry's builder field directly and never calls `edit()`. A handler that only reads the accumulated `currentClass()` after an editor contributes nothing of its own to the written-back class.

### ENGINE-TRACKING-6 — The read selector is whether a builder exists, not whether the class is changed
- **kind:** info
- **depends:** ENGINE-TRACKING-4

The model a handler reads through `currentClass()` and the model written back are the same value, the accumulated builder state when a builder exists and otherwise the original, so read and write semantics cannot drift. The selector is not "the class is changed", because a builder can exist between `edit()` and its first mutation while the class is still unchanged, and the live state must be handed back in that window.

### ENGINE-TRACKING-7 — Building a snapshot on every read is idempotent and non-destructive
- **kind:** info
- **depends:** ENGINE-TRACKING-4

`KekropClassBuilder.build()` copies and seals copies, leaving the builder mutable and idempotent, so building a fresh snapshot per read neither corrupts the in-progress builder nor accumulates state, and a later `editClass()` keeps editing the same builder.

### ENGINE-TRACKING-8 — Entry.changed reads the builder's own mutation flag
- **kind:** info
- **depends:** ENGINE-TRACKING-1, MODEL-MUTATION-1

`Entry.changed()` is `bornChanged || (builder != null && builder.isMutated())` rather than a field set at `edit()` time. The model-side half is in `kekrop-model` (MODEL-MUTATION-1): `KekropClassBuilder` records that a mutator was called, and no constructor, `build()` or `validate()` sets it. Re-entering an already-registered class repositions the cursor without replacing its entry, so an accumulated builder is preserved.

### ENGINE-TRACKING-9 — The rule is not a value-level dirty check
- **kind:** info
- **depends:** ENGINE-TRACKING-1, FRAMEWORK-TRACKING-10, MODEL-MUTATION-9

The engine relies on the builder's mutated flag, which records "a mutator was called", not "a value differs" (MODEL-MUTATION-9). It does not pretend to be a precise dirty check; change tracking is per whole class (FRAMEWORK-TRACKING-10).

### ENGINE-TRACKING-11 — A classpath entry never becomes changed, and relocation marks the class through real mutators
- **kind:** info
- **depends:** ENGINE-TRACKING-1

`Entry.edit()` fails fast for a read-only classpath entry before a builder can exist, so such an entry can never become changed. `ClassWorld.relocateBodyToHelper` calls `entry.edit()` and then real mutators (`withoutMethod`, `withMethod`).
