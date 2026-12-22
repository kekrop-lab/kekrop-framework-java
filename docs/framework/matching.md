### FRAMEWORK-MATCHING-1 — Annotations in the model are structural and matched by name
- **kind:** info

The model stores an annotation as a type name plus parameters, not as a live Java annotation object. Handlers are matched to a class by the annotation name, so the engine needs no annotation class loaded to dispatch.

### FRAMEWORK-MATCHING-2 — The engine never classloads the annotated user classes or their neighbors
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-1

A run reads target and neighbor classes through the Class-File API (`kekrop-bytecode`), never through `Class.forName` or a class loader. This removes a whole class of class-loader problems. A neighbor absent from the classes folder is resolved from the compile classpath as a plain resource read (`getResourceAsStream`), still without loading it.

### FRAMEWORK-MATCHING-3 — Reading an annotation name off the Class a handler hands over is not classloading user code
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-2

A handler declares the annotation type it serves through `handles()` and `after()` (for example `MakeBuilder.class`). That annotation class is the handler's own build-time dependency, and the engine reads only its name. What the engine avoids is loading the annotated classes and their neighbors, which are always read through the Class-File API.

### FRAMEWORK-MATCHING-4 — An annotation author marks a trigger once with @KekropTrigger
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-1, API-TRIGGER-6, API-TRIGGER-1, API-TRIGGER-2

The marker `@KekropTrigger` goes once on the declaration of a feature annotation to say that a build-time handler reacts to it (API-TRIGGER-6); the end developer using the annotation writes nothing extra. The marker is readable by name straight from the compiled `.class` file (API-TRIGGER-2), yet adds nothing to the shipped app, and may be placed only on annotation declarations (API-TRIGGER-1).

### FRAMEWORK-MATCHING-5 — A class that carries no handled annotation is skipped before its model is built
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-1

`AnnotationScanner` harvests annotation names from the class bytes and selects the class only if they intersect the handled-annotation set of the chain; with no handlers nothing is selected. The skipped class is never read into the model, so only classes a handler could act on pay for model building. The scan parses each method, including its body, so a class that is malformed anywhere, a corrupt method body included, fails the run with an `EngineException` naming the class and wrapping a `BytecodeException`, whether or not it carries a handled annotation.

### FRAMEWORK-MATCHING-6 — A handler is dispatched when its annotation is on the class or on a declared plain method
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-5

For a class that passed the scan, `KekropEngine` selects, in chain order, every handler whose annotation name is present on the class itself or on any of its declared plain methods. A class with the handled annotation only on a method is still dispatched, and the handler receives the triggering methods through `Context`; a class-level-only trigger yields none.

### FRAMEWORK-MATCHING-7 — Annotations on fields, constructors, initializers, parameters and record components do not dispatch a handler
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-6

The scan is wider than the dispatch: it sees annotations at every site, so such a class passes the scan, but dispatch looks at the class and its declared plain methods only, and a class with no matching handler is neither registered nor changed.

### FRAMEWORK-MATCHING-8 — A trigger annotation with no loaded handler produces one WARN per annotation and never fails the build
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-4

When a scanned class that carries no handled annotation carries an annotation whose own type is meta-annotated `@KekropTrigger`, `UnhandledTriggerDiagnostic` logs one WARN naming the class and the annotation, once per annotation however many classes carry it. An ordinary annotation, or one whose type is absent from the classpath, yields no WARN. The marker is recognized by its literal fully-qualified name `org.kekrop.api.KekropTrigger`; the diagnostic only ever adds a WARN and never throws.

### FRAMEWORK-MATCHING-9 — The unhandled-trigger WARN exists to catch a forgotten handler dependency
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-8

Without it, adding the light `kekrop-<feature>` lib and the annotation but forgetting the handler on the plugin classpath makes the annotation silently do nothing. With it, the common failure is loud at almost no cost, because the class scan is already running.
