### FRAMEWORK-EXCEPTIONS-1 — Exception naming is deliberately non-uniform across modules
- **kind:** info

Exceptions on the app-facing runtime surface carry the `Kekrop` prefix (for example `KekropStructureException` in `kekrop-model`, `KekropDatabaseException`, `KekropLifecycleException`, `KekropPagingException`), because a simple-name collision in a user's own `catch` block is likely there. Build-time internals use bare names (`BytecodeException`, `EngineException`, `HandlerDescriptorException`), which a user rarely catches. `WrongAnnotationException` keeps its bare name for the same reason. A uniform prefix would add noise without disambiguating anything.
