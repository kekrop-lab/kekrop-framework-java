### DATABASE-HANDLER-SUPPORT-1 — Generated bodies call GeneratedSupport instead of String.equals, Arrays.asList and direct map construction
- **kind:** req

`org.kekrop.database.core.metadata.GeneratedSupport` (`kekrop-database-core`) is an ordinarily `javac`-compiled utility with static `stringEquals`, `listOf` and `mapOf` methods. The `kekropAttributeValue` dispatch calls `stringEquals`, the baked lists call `listOf`, and the registrar's field-name map calls `mapOf`.

### DATABASE-HANDLER-SUPPORT-2 — The indirection exists because the engine's external-call resolver can fail to read two JDK owners on some build JDKs
- **kind:** info
- **depends:** ENGINE-EXTERNAL-1, BYTECODE-BRIDGES-3, BYTECODE-BRIDGES-4, DATABASE-CORE-VALUES-7

`ClasspathExternalCallResolver` reads the call's real owner class off the build JDK to confirm the method and derive the opcode (ENGINE-EXTERNAL-1). On some build JDKs that read fails for `java.lang.String` (a covariant-return bridge pair for `resolveConstantDesc`, added by `Constable`, collapses into a false duplicate method under the model's method equality, BYTECODE-BRIDGES-3, BYTECODE-BRIDGES-4) and independently for `java.util.Arrays` (`asList` is not found by the same walk).

### DATABASE-HANDLER-SUPPORT-3 — The real call happens inside the helper's javac-compiled body and the indirection changes no observable contract
- **kind:** info
- **depends:** DATABASE-HANDLER-SUPPORT-2, ENGINE-EXTERNAL-19

Routing every such call through a freshly compiled class with none of those quirks sidesteps the read without changing the engine. `KekropDatabase` and `KekropEntity` calls need no such shield: they are ordinarily compiled classes on the run's classpath and are resolved directly (ENGINE-EXTERNAL-19).
