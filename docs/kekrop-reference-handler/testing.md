### REFERENCE-HANDLER-TESTING-1 — The handler is tested by running the real engine over real compiled fixtures
- **kind:** info
- **depends:** REFERENCE-HANDLER-PLACEMENT-1

The handler's tests stage javac-compiled fixture enums into a scratch classes directory and run the real `KekropEngine` over it, with the handler discovered through `ServiceLoader` exactly as the plugin does. Nothing is mocked: the model, the write-side compiler and the resource write-back are the production ones, and every generated class is verified through the shared helper over `ClassFile.verify` and then loaded and invoked.

### REFERENCE-HANDLER-TESTING-2 — The end-to-end oracle is a maven-invoker sandbox of separately built modules
- **kind:** info
- **depends:** REFERENCE-HANDLER-ENDTOEND-1, REFERENCE-HANDLER-ENDTOEND-4, PAGING-STRUCTURE-2, REFERENCE-HANDLER-WIRING-1

The sandbox builds modules separately with the real kekrop-maven-plugin and this handler, and each application's own suite is the oracle. It seeds no kekrop-database and no kekrop-database-handler (PAGING-STRUCTURE-2). A second sandbox, `manual-wiring`, builds the same sources twice in one nested reactor: `single` with the descriptor of `kekrop-reference` alone and `manual` with this handler also listed under the plugin; the output of the two is identical (REFERENCE-HANDLER-WIRING-1).
