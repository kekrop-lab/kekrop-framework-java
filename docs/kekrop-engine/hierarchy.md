### ENGINE-HIERARCHY-1 — The class-hierarchy resolver answers from this run's models, then the compile classpath, then the JDK
- **kind:** req
- **depends:** ENGINE-CLASSPATH-1, BYTECODE-FACADE-7

For a type name the resolver answers the superclass and whether the type is an interface, trying in this order: the models of the run's `ClassWorld`, then the compile classpath through the shared classpath cache (ENGINE-CLASSPATH-1), then the JDK. The first source that knows the type answers; a later source is not consulted.

### ENGINE-HIERARCHY-2 — A class created or re-parented in the run answers from its model, not from its bytes on disk
- **kind:** req
- **depends:** ENGINE-HIERARCHY-1

A type that a handler created in the run, or whose supertype a handler changed, answers with the model's superclass and interface flag even when a `.class` for it exists on the classpath. A type known only to the run's models resolves too.

### ENGINE-HIERARCHY-3 — The resolver never classloads a type
- **kind:** req
- **depends:** ENGINE-HIERARCHY-1, FRAMEWORK-MATCHING-2

A classpath or JDK type is answered by parsing its class-file bytes read as a resource; the type is never loaded or initialized by a class loader.

### ENGINE-HIERARCHY-4 — An unresolvable type fails the write with a BytecodeException and never falls back to Object
- **kind:** req
- **depends:** ENGINE-HIERARCHY-1

When no source knows a type, the resolver throws a `BytecodeException` whose message names the unresolved type and the class being written. It never answers `Object` as a guess for an unknown supertype.

### ENGINE-HIERARCHY-5 — The engine passes the resolver on every class write
- **kind:** req
- **depends:** ENGINE-HIERARCHY-1, BYTECODE-FACADE-7

Every `write(model, WriteOptions)` call the engine makes carries the class-hierarchy resolver of the run in its `WriteOptions`, for a created class and for a re-emitted one alike.
