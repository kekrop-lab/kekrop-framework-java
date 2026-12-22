### LOGGER-HANDLER-TESTING-1 — The handler is covered by unit tests over a stub Context and by invoker sandboxes through the real Maven plugin
- **kind:** info
- **depends:** FRAMEWORK-DISCOVERY-12

Unit tests drive the handler through a stub engine `Context` that hands out the same builder for repeated `editClass` calls, as the engine's one-builder-per-class contract does. Invoker sandboxes, which live under `src/it` of `kekrop-maven-plugin` and not in this module (FRAMEWORK-DISCOVERY-12), build real classes through the published `kekrop-maven-plugin` with this handler resolved through the descriptor of `kekrop-logger`, and one of them with the handler also listed by hand under the plugin; they check the woven class structurally and with the shared verification helper over `ClassFile.verify`, and execute it in an isolated class loader whose parent is the platform loader, so that `KekropLogger` takes its JUL fallback.
