### ENGINE-DISPATCH-1 — Handler matching looks at class-level and declared-method annotations
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-6

`KekropEngine.matchingHandlers` builds the set of present annotation names from `getAnnotationMap()` of the class and of every declared plain method (`getDeclaredMethods()`), and matches handlers against the union, in chain order. The match is by name only and never classloads the user's annotation, exactly as for the class level.

### ENGINE-DISPATCH-2 — A handler fires when its annotation sits on the class or only on a method
- **kind:** req
- **depends:** ENGINE-DISPATCH-1, FRAMEWORK-MATCHING-6

A class carrying a handled annotation only on a declared method selects that handler and its `handle()` fires, as does a class carrying it at class level.

### ENGINE-DISPATCH-4 — Only declared plain methods are member trigger sites
- **kind:** info
- **depends:** ENGINE-DISPATCH-1, FRAMEWORK-MATCHING-7

`getDeclaredMethods()` returns plain methods only, so constructors, static and instance initializers, fields, method parameters and record components are not member trigger sites. No handler needs them yet.

### ENGINE-DISPATCH-5 — Context.triggeringMethods returns the annotated methods of the handled class with their annotations
- **kind:** req

For a handler triggered by a method-level annotation, `Context.triggeringMethods()` returns one `MethodTrigger` per declared plain method of the handled class that carries the running handler's annotation, pairing the method with the matched `KekropAnnotation`, whose parameters the handler reads. For a handler triggered at class level only the list is empty.

### ENGINE-DISPATCH-10 — A class-level trigger annotation stays reachable through the current class model
- **kind:** info
- **depends:** ENGINE-DISPATCH-5

A handler that needs the annotation which triggered it at class level reads it from `currentClass().getAnnotationMap()`, because `triggeringMethods()` is the member view only. Guidance for handler authors.

### ENGINE-DISPATCH-6 — The trigger list is in declaration order, unmodifiable and rebuilt before every handle call
- **kind:** info
- **depends:** ENGINE-DISPATCH-5

The list follows declaration order and is unmodifiable. Before every `handle()` the engine rebuilds it, so a class-level-only trigger resets the list to empty and no earlier handler's set leaks. It drives body wrapping, which needs a plain method's identity (name and parameters) to locate and wrap it.

### ENGINE-DISPATCH-7 — The engine owns the annotation-name match and ClassWorld only mediates
- **kind:** info
- **depends:** ENGINE-DISPATCH-5

`KekropEngine.triggeringMethods(model, handler)` uses the same name match as the dispatch decision (`handler.handles().getName()`), so the trigger set cannot drift from the dispatch decision. `ClassWorld` performs no matching and returns the stored list verbatim. Triggers come from the entered (original) model, not the accumulated builder snapshot, and a plain method's name and parameters still locate it inside `editClass()`.
