### MODEL-STRUCTURE-1 — KekropClass and its subtypes are the immutable root of the model tree
- **kind:** info

`KekropClass` (and its subtypes) lives in `org.kekrop.model.ast.class_...`. It is the immutable model of a class, interface, enum, annotation or record, and the root of the tree.

### MODEL-STRUCTURE-2 — Members, builders and read-only collections sit next to their nodes
- **kind:** info

* `KekropMethod`, `KekropField` and the other nodes for class members and their contents are immutable and live in `org.kekrop.model.ast...`.
* Each node has a `*Builder` next to it: the mutable builder is the only legal way to create or change a node.
* `ReadOnlyKekrop*List` / `ReadOnlyKekrop*Map` live in `org.kekrop.model.collection...` and are the read-only collections of the public model API.

### MODEL-STRUCTURE-3 — The model knows nothing about bytecode and exists only at build time
- **kind:** info

The model is a plain, immutable-once-`seal()`-ed object graph with no notion of bytecode (the model-independent-of-bytecode invariant). It is the bottom link of the dependency spine `model <- bytecode <- engine <- maven-plugin`: `kekrop-bytecode` depends on it, and it depends on nothing else in the framework.
It never ships into a user's app runtime; it exists only inside the Maven plugin process while a build runs, holding the classes being processed.

### MODEL-STRUCTURE-4 — Each AST node lives in its own package
- **kind:** info
- **depends:** MODEL-JPMS-2

One node per package; collection wrappers live in a nested `list` / `map` subpackage. This isolation is intentional and must be preserved. All package segments follow the all-lowercase convention (a trailing `_` only for a Java keyword, e.g. `class_`). MODEL-JPMS-2 depends on this layout.

### MODEL-STRUCTURE-5 — Top-level entities, helper structures and base abstractions carry the Kekrop prefix
- **kind:** info

All top-level JVM entities (`KekropClass`, `KekropMethod`, `KekropField`), auxiliary model structures (`KekropVariable`), core collection wrappers (`KekropExpressionList`, `KekropStatementList`) and base AST interfaces (`KekropExpression`, `KekropStatement`, `KekropInstruction`) must have the `Kekrop` prefix. It is non-negotiable: it prevents collisions with standard Java APIs such as `java.sql.Statement`.

### MODEL-STRUCTURE-6 — Concrete AST leaf nodes carry no Kekrop prefix
- **kind:** info
- **depends:** MODEL-STRUCTURE-5

Concrete implementations of AST nodes (the leaves of the tree) must not use the `Kekrop` prefix, to avoid verbosity; their domain is understood through inheritance. Example: `IntLiteralExpression`, not `KekropIntLiteralExpression`. Reserved Java keywords in names take a trailing underscore (`class_`, `int_`).

### MODEL-STRUCTURE-7 — Users do not extend the model internals and go through builders and public interfaces
- **kind:** info

External users must not extend the internal classes of the model package and interact with it only through the provided builders and public interfaces. Constraints that rely on developer discipline (such as singleton checks in builders) are acceptable inside the package.

### MODEL-STRUCTURE-8 — The model lives under the root package org.kekrop.model
- **kind:** info

Root package: `org.kekrop.model`. The AST tree is under `org.kekrop.model.ast`; the shared collection framework is under `org.kekrop.model.collection`; related support packages are `modifier` (under `ast`) and `utils`.
