### BYTECODE-SEALING-1 — A sealed type is written as a PermittedSubclasses attribute, with no access bit
- **kind:** req

Neither `SEALED` nor `NON_SEALED` has an `access` bit. On write `ClassEmitter.emitPermittedSubclasses` emits one `visitPermittedSubclass(internalName)` per entry of `getPermittedSubclassList()`; the attribute is the bytecode form of `SEALED`. An empty list emits nothing.

### BYTECODE-SEALING-2 — SEALED is derived on read from the presence of PermittedSubclasses
- **kind:** req

If the parsed `ClassModel` carries a `PermittedSubclassesAttribute` with any entry, the reader adds `KekropModifier.SEALED` and populates `permittedSubclassList` (via `withPermittedSubclass`); the two are coupled, mirroring `KekropClassBuilder.validate()`, which rejects `SEALED` with an empty list and a non-empty list without `SEALED`. The modifier and the list are derived together in the plain and interface build paths.

### BYTECODE-SEALING-3 — NON_SEALED has no bytecode marker and is dropped on read
- **kind:** req

A `non-sealed` type carries no flag and no attribute, byte-identical to a plain class, so `NON_SEALED` is never added on read. A model carrying `NON_SEALED` emits no marker: `write(read(bytes))` stays byte-faithful and `read(write(model))` drops it, an accepted source-only loss.

### BYTECODE-SEALING-4 — Sealed types are carried by plain classes and interfaces
- **kind:** req
- **depends:** BYTECODE-SEALING-2

Carriers: `KekropPlainClass` and `KekropInterface` (sealed interfaces are JLS-legal). A sealed type cannot also be `FINAL`; the builder `validate()` already enforces that.

### BYTECODE-SEALING-5 — A sealed interface can be built because the interface builder accepts SEALED and NON_SEALED
- **kind:** info
- **depends:** BYTECODE-SEALING-4, BYTECODE-ANNOTATIONS-6, MODEL-MODIFIERS-2

The interface builder admits `SEALED` and `NON_SEALED` beside `ABSTRACT` and `STRICTFP`; the sealed/permitted coupling stays owned by the base `KekropClassBuilder.validate()` (MODEL-MODIFIERS-2). Without it the interface carrier could not be built, exactly parallel to the annotation-parameter `KekropEnumConstantRef` holder (BYTECODE-ANNOTATIONS-6).
