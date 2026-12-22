### MODEL-JPMS-1 — kekrop-model is a named JPMS module with sealed AST roots
- **kind:** info

`kekrop-model` is a named JPMS module (`module-info.java`, module `org.kekrop.model`). The AST root interfaces `KekropStatement` and `KekropExpression` (with `KekropExpression extends KekropStatement`) are `sealed`, permitting exactly the concrete node classes of this module; every leaf node is `final`, or `non-sealed` where it is itself a base. Payoff: compiler-checked exhaustiveness for the AST type-dispatchers in `kekrop-bytecode` / `kekrop-engine` (pattern switches): a new node with an unhandled `case` fails to compile.

### MODEL-JPMS-2 — Sealing across one-node-per-package needs a named module
- **kind:** info
- **depends:** MODEL-JPMS-1, MODEL-STRUCTURE-4

`sealed` needs every permitted subtype reachable under the same sealing scope. Under the JLS a sealed type in the unnamed module may permit only subtypes in the same package; in a named module, subtypes anywhere in that module. This module keeps one node per package, so the same-package rule is a non-starter and collapsing the packages would violate MODEL-STRUCTURE-4. A named module lifts the constraint to "same module".

### MODEL-JPMS-3 — Only kekrop-model becomes a named module and the reactor is not migrated
- **kind:** info
- **depends:** MODEL-JPMS-2

Only `kekrop-model` needs the descriptor: the sealed hierarchy lives entirely here, and a named module is freely readable by the still-unnamed `kekrop-bytecode`, `kekrop-engine` and `kekrop-maven-plugin` on the classpath (an unnamed module reads every named module). `ServiceLoader` handler discovery and the Maven plugin are untouched.

### MODEL-JPMS-4 — The module descriptor exports the public-type packages and keeps annotations compile-only
- **kind:** info
- **depends:** MODEL-JPMS-1

`module org.kekrop.model { exports ...; requires static transitive org.jetbrains.annotations; }`. It exports every package carrying public types used downstream (the safe baseline preserves classpath accessibility; tighten only where a package has no external consumer). Annotations are compile-only, hence `requires static`; `transitive` because `@NotNull` / `@Nullable` appear in exported signatures, else `-Xlint:exports` flags each one. No `provides`, `uses` or `opens`: the module neither publishes nor consumes services and nothing reflects into it.

### MODEL-JPMS-5 — The sealed roots permit only subtypes inside kekrop-model
- **kind:** req
- **depends:** MODEL-JPMS-1, BYTECODE-FINALLY-6

`KekropStatement` and `KekropExpression` are sealed interfaces, and every permitted subtype lives in `kekrop-model`. The synthetic write-side node `ResourceCloseStatement` in `kekrop-bytecode` is not a model node: it rides the write-side-internal seam `FinallyBody` instead of implementing the model interface (BYTECODE-FINALLY-6).

### MODEL-JPMS-7 — Sealing and the module descriptor change no emitted bytecode
- **kind:** info
- **depends:** MODEL-JPMS-1

`sealed` and `module-info` are compile-time contracts with no behavioural change.

### MODEL-JPMS-8 — External code cannot implement the sealed AST roots
- **kind:** info
- **depends:** MODEL-JPMS-1

External code cannot implement `KekropStatement` / `KekropExpression`, and `kekrop-model` is a named module. In exchange the AST subtype set is compiler-enforced: adding a node forces a `permits` update, and an exhaustive switch over the set is checked.

### MODEL-JPMS-9 — Exported builders have an explicit public no-arg constructor and exceptions are Serial-annotated
- **kind:** info
- **depends:** MODEL-JPMS-1

Every exported `*Builder` class carries an explicit `public` no-arg constructor (JPMS `missing-explicit-ctor` hygiene), and the model exception classes carry `@java.io.Serial`.
