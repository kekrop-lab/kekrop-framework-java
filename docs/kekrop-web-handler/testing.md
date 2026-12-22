### WEB-HANDLER-TESTING-1 — Generated code is proven by building it to real bytecode, verifying it, loading it and invoking it
- **kind:** info

Every generator suite builds the generated classes to real bytecode, runs the shared verification helper over `ClassFile.verify`, then loads the classes and invokes the generated paths. A verification pass without a real load alone can miss a `VerifyError` that only a real load catches, and a suite that asserts on a model or a hand-built harness misses descriptor defects: a hand-built-model suite is not enough on its own.

### WEB-HANDLER-TESTING-4 — The end-to-end oracle of the module is the standing kekrop-web-e2e rig
- **kind:** info
- **depends:** WEB-HANDLER-TESTING-1, WEB-E2E-TESTING-4

The rig builds a real sample application with the real plugin and this handler and exercises it over real HTTP and WebSocket (WEB-E2E-TESTING-4). The module has no `src/it` directory of its own, so its `req` facts are pinned from `kekrop-web-handler/src/test` and `kekrop-web-e2e/src/it`, both of them configured test paths.
