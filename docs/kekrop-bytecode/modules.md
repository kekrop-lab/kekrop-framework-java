### BYTECODE-MODULES-1 — A module descriptor is translated through the separate readModule and writeModule pair
- **kind:** req

`readModule(byte[])` returns a `KekropModule` and `writeModule(KekropModule)` returns the bytes of a `module-info.class`; `read(byte[])` and `write(KekropClass)` are untouched. Same `BytecodeException` and `ClassFile.verify` contract as the class pair. Classes: `ModuleModelVisitor` (reads the `ModuleAttribute` of the parsed `ClassModel`) and `ModuleEmitter`.

### BYTECODE-MODULES-2 — module-info does not fit KekropClass, so it bypasses it
- **kind:** info
- **depends:** BYTECODE-MODULES-1

The name `module-info` is not a valid qualified identifier (the hyphen), so `KekropClassBuilder.withQName` would throw `KekropStructureException`; and `ACC_MODULE` has no `KekropClass` subtype and a module-info has no members. `KekropModule` is already a self-contained aggregate that the model attaches as a field (`KekropClass.getModule()`), so a standalone pair matches the model's shape. The `getModule()` field stays available for an ordinary class the engine associates with a module.

### BYTECODE-MODULES-3 — The module round trip covers name, open flag, requires, exports, opens, uses, provides and annotations
- **kind:** req
- **depends:** BYTECODE-MODULES-1

Covered: module name, `open` (`ACC_OPEN`, `KekropModuleDescriptor.isOpen()`), `requires` (static, transitive), `exports` and `opens` (package plus to-modules), `uses` and `provides` (service plus implementations), and module annotations.

### BYTECODE-MODULES-4 — Module and requires names stay dotted, packages and service classes convert between dotted and internal form
- **kind:** req
- **depends:** BYTECODE-MODULES-3

A module, `requires` and `to`-module name is dotted in both the model and the Module attribute (no conversion). A package (`exports`/`opens`) and a service or implementation class (`uses`/`provides`) is dotted in the model but internal (slash) in bytecode, so the translator converts `.` and `/` at the boundary, as for class names.

### BYTECODE-MODULES-5 — Module version, main class and mandated/synthetic flags are dropped on read
- **kind:** req
- **depends:** BYTECODE-MODULES-3

The model has no module version, no `ModuleMainClass`, no explicit packages list (`ModulePackages`) and no `mandated`/`synthetic` flags on the module or on `requires`/`exports`/`opens`; `KekropRequirement` carries only `isStatic`/`isTransitive`, `KekropExport`/`KekropOpening` only the package and `toModules`. These are dropped on read; on write the version is `null` and no `ModuleMainClass` or `ModulePackages` attribute is written.

### BYTECODE-MODULES-6 — java.base is written as an ordinary requires
- **kind:** info
- **depends:** BYTECODE-MODULES-5

No `mandated` bit is written; `ClassFile.verify` confirms the module stays valid without it, since the JVM needs the bit only for exact byte fidelity.

### BYTECODE-MODULES-7 — Module annotations are class-level annotations on module-info and reuse the annotation pair
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-1

They are read and written by `AnnotationModelVisitor` and `AnnotationEmitter`. `KekropModule.equals` compares name and descriptor only, not the annotation map, so module annotations are asserted field by field through `getAnnotationMap()`.
