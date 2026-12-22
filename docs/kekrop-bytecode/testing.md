### BYTECODE-TESTING-1 — Every emitting suite verifies its output with ClassFile.verify before loading it
- **kind:** info
- **depends:** BYTECODE-FACADE-8, BYTECODE-LOWERING-7

Output validity is a test gate, not a production check: the verifier is reached through one shared test helper over `ClassFile.verify`, published in the `kekrop-bytecode` test-jar, and `ClassEmitter` does not run it. The helper takes a hierarchy over the classes a test compiled in memory plus the JDK. Every produced `byte[]` in the round-trip suites must pass it, and the generated-body suites additionally load the class and execute it (BYTECODE-LOWERING-7). `ClassFile.verify` does not check linkage, so a reference to an absent member passes it and fails only at run time.

### BYTECODE-TESTING-3 — The oracle for bodies is bytecode equivalence for opaque bodies and execution for generated ones
- **kind:** info
- **depends:** BYTECODE-OPACITY-8, BYTECODE-LOWERING-7

An opaque body is checked by byte equality of its `Code` attribute after re-emit (`write(read(bytes))` against `bytes`, a relocated body against its source) plus the helper, never by AST identity. A generated body has no read side and is checked by execution (BYTECODE-LOWERING-7).

### BYTECODE-TESTING-4 — Re-emit is checked for idempotence and validity over a corpus compiled at test time
- **kind:** info
- **depends:** BYTECODE-TESTING-3

A curated corpus compiled at test time is re-emitted twice and the second result must equal the first, pass the helper and load and link through a custom class loader.
