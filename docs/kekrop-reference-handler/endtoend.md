### REFERENCE-HANDLER-ENDTOEND-1 — Enums from separately built modules are merged into one collection ordered by key
- **kind:** req
- **depends:** REFERENCE-COLLECTION-3, REFERENCE-ORDERING-1, REFERENCE-HANDLER-SERVICES-2

An application whose class path holds an interface module and two enum modules, each built with the real handler, gets one `all()` ordered by key even though the keys of the two modules interleave.

### REFERENCE-HANDLER-ENDTOEND-2 — get, contains, page and filtered page serve the merged collection
- **kind:** req
- **depends:** REFERENCE-HANDLER-ENDTOEND-1, REFERENCE-LOOKUP-1, REFERENCE-PAGING-4

`get` and `contains` find an element from either module, an absent key gives `null` and `false`, a page slices the merged collection and reports the merged total, and a filtered page counts only the matching elements.

### REFERENCE-HANDLER-ENDTOEND-3 — The handler and the engine are absent from the application class path
- **kind:** req
- **depends:** REFERENCE-HANDLER-WIRING-3, FRAMEWORK-PAIRS-2

`Class.forName` of `org.kekrop.reference.handler.ReferenceDataHandler` and of `org.kekrop.engine.Handler` throws `ClassNotFoundException` in the application: the handler reaches the build's handler layer only.

### REFERENCE-HANDLER-ENDTOEND-4 — A key repeated across separately built modules fails the combined application's load naming both constants
- **kind:** req
- **depends:** REFERENCE-HANDLER-DUPLICATE-2, REFERENCE-FAILURE-1, REFERENCE-LOADING-3

Combining the module defining `user.read` with a third module repeating it makes `References.all` throw `KekropReferenceException` naming the key and both constants with their enums. Every later access fails the same way (REFERENCE-LOADING-3), never degrading into a silent partial collection.
