### FRAMEWORK-FLOW-1 — A user gets generated code by annotating, running a normal build, and writing no generator call
- **kind:** info

The user takes a ready-made annotation (for example `@Loggable`) or writes their own (for example `@MakeBuilder`) with a handler class beside it that says what to do with whatever the annotation marks. They put the annotation on a class, method or field and run a normal build (`mvn package`). The plugin wakes right after compilation, takes into work only the classes that carry an annotation some handler handles, reads them into the model, runs the handlers, and writes back only what changed. The user's classes grew whatever the handlers intended.

### FRAMEWORK-FLOW-2 — The generate and generate-test goals drive the engine after compilation; seal-schema-changes runs release actions outside it
- **kind:** info
- **depends:** FRAMEWORK-FLOW-1, FRAMEWORK-DISCOVERY-5, FRAMEWORK-RELEASE-2, MAVEN-PLUGIN-GENERATE-1, MAVEN-PLUGIN-GENERATETEST-1

The same engine run is started by two plugin goals: `generate` over the compiled main classes and `generate-test` over the compiled test classes. Each takes the folder of `.class` files and the project classpath from Maven, builds the class loader (FRAMEWORK-DISCOVERY-5) and hands both to the engine; neither transforms anything itself. The third goal, `seal-schema-changes`, runs release actions and never starts an engine run (FRAMEWORK-RELEASE-2). The goals' declarations are MAVEN-PLUGIN-GENERATE-1 and MAVEN-PLUGIN-GENERATETEST-1.

### FRAMEWORK-FLOW-3 — One engine run is a single pass: discover, order, select, read, dispatch, run-complete, write back
- **kind:** info
- **depends:** FRAMEWORK-FLOW-2, ENGINE-DISCOVERY-1, ENGINE-CHAIN-2, FRAMEWORK-MATCHING-5, FRAMEWORK-MATCHING-6, FRAMEWORK-ORDERING-12, FRAMEWORK-ORDERING-13, FRAMEWORK-TRACKING-3, ENGINE-RUN-2

The engine loads the handlers (ENGINE-DISCOVERY-1) and builds the validated chain once (ENGINE-CHAIN-2). It then walks every `.class` file under the classes folder: the pre-filter selects the class (FRAMEWORK-MATCHING-5), the class is read into the shared model, and the matching handlers run in chain order (FRAMEWORK-MATCHING-6, FRAMEWORK-ORDERING-12). Then `runComplete` runs once per handler (FRAMEWORK-ORDERING-13) and the changed classes are written back (FRAMEWORK-TRACKING-3). No recursion, no second pass. The full ordered step list, including the anonymous-class desugar and the generated-output manifest, is ENGINE-RUN-2.

### FRAMEWORK-FLOW-4 — Each next handler sees the previous handler's result, not its own copy
- **kind:** info
- **depends:** FRAMEWORK-ORDERING-12, FRAMEWORK-TRACKING-1

Handlers work on one shared model that accumulates through builders, so a later handler sees what an earlier one added and does not clobber it. A neighbor class and a new class are pulled into the same world on demand.

### FRAMEWORK-FLOW-5 — Kekrop is not an annotation processor: it runs after javac through the Class-File API and pays with a second registration place
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-4, FRAMEWORK-OPACITY-4, BYTECODE-VERSION-3, BYTECODE-VERSION-7

Kekrop does not hook into `javac` as an annotation processor and does not edit the compiler's internal AST, so it has no tie to `javac` internals. It reads and rewrites bytecode through the JDK Class-File API, so the class-file versions the build can read are bounded by the build JDK (BYTECODE-VERSION-3, BYTECODE-VERSION-7). It does this in a separate pass after `javac` and finds handlers through its own plugin, which costs a second place to register: the plugin declaration, with the heavy `*-handler` in the plugin's handler layer, resolved through the lib's descriptor or listed under the plugin dependencies (FRAMEWORK-DISCOVERY-4). Changing the body of an existing method is possible only by delegation (FRAMEWORK-OPACITY-4). The split between the light lib and the heavy handler is the guarantee that codegen does not leak into the runtime.

### FRAMEWORK-FLOW-7 — A boxed feature generates by adding classes beside the user's class or by filling in absent bodies
- **kind:** info
- **depends:** FRAMEWORK-FLOW-1, FRAMEWORK-OPACITY-1

The web feature emits brand-new dispatcher and registrar classes and never edits the controller class, whose method bodies the user writes. The database feature fills in persistence methods the user left absent (declared on the contract interface, so `javac` compiles them) and, by that feature's method-is-the-boundary rule, leaves a method that already has a body alone (the opacity rule of FRAMEWORK-OPACITY-1 applies as for `@Loggable`).
