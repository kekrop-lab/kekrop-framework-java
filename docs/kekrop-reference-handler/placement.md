### REFERENCE-HANDLER-PLACEMENT-1 — ReferenceDataHandler is the one handler owning @ReferenceData and is discovered through ServiceLoader
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-1, FRAMEWORK-PAIRS-4

`handles()` returns `ReferenceData.class`, the class carries `@AutoService(Handler.class)`, and `HandlerLoader` finds exactly one handler owning `@ReferenceData` on the class path.

### REFERENCE-HANDLER-PLACEMENT-2 — @ReferenceData on anything but an enum fails the build naming the type and its kind
- **kind:** req

A class, an interface, a record or an annotation type throws `EngineException` whose message holds `@ReferenceData is only valid on an enum`, the quoted qualified name of the type and its kind (`is a class`, `is an interface`, `is a record`, `is an annotation type`), and the advice to turn it into an enum implementing an interface that extends `org.kekrop.reference.KekropReference` or to remove the annotation.

### REFERENCE-HANDLER-PLACEMENT-3 — An enum implementing no interface that extends KekropReference fails the build naming the enum and its declared interfaces
- **kind:** req
- **depends:** REFERENCE-HANDLER-HIERARCHY-4

This covers an enum declaring no interface and one declaring only unrelated interfaces (for example `java.lang.Runnable`). The `EngineException` holds the quoted enum name, `implements no interface that extends org.kekrop.reference.KekropReference` and the list of declared interfaces; when some interface could not be read, the message also lists those (REFERENCE-HANDLER-HIERARCHY-4).

### REFERENCE-HANDLER-PLACEMENT-4 — The handler declares no ordering constraint
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-7, ENGINE-SPI-2

`after()` keeps the default of ENGINE-SPI-2, an empty set: the handler reads only the enum's own hierarchy and creates only a brand-new class, so no other handler's output is a precondition.

### REFERENCE-HANDLER-PLACEMENT-5 — An enum implementing only the bare KekropReference fails the build with advice to declare an application interface
- **kind:** req
- **depends:** REFERENCE-HANDLER-PLACEMENT-3

The message ends with the advice to declare an application interface such as `interface Permission extends KekropReference<String>` and says that implementing `KekropReference` itself is not enough, because the collection is identified by that interface.

### REFERENCE-HANDLER-PLACEMENT-6 — The second build error mirrors the runtime rule one step earlier
- **kind:** info
- **depends:** REFERENCE-HANDLER-PLACEMENT-5, REFERENCE-FAILURE-7

The runtime rule is "an enum implementing `KekropReference` directly and no application interface has no collection to join" (REFERENCE-FAILURE-7); the build reports it earlier and names the enum.

### REFERENCE-HANDLER-PLACEMENT-7 — One bad @ReferenceData fails the whole run and leaves no partial output behind
- **kind:** req
- **depends:** REFERENCE-HANDLER-PLACEMENT-3, REFERENCE-HANDLER-SERVICES-1

A build holding a valid enum and a misplaced one throws `EngineException` and writes neither the services entry nor the valid enum's registration class.

### REFERENCE-HANDLER-PLACEMENT-8 — Placement errors are EngineException, the build-time exception idiom
- **kind:** info
- **depends:** FRAMEWORK-EXCEPTIONS-1

A build-time handler failure is an `EngineException`; cross-module exception naming is deliberately non-uniform (FRAMEWORK-EXCEPTIONS-1).
