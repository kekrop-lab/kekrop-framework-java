### BYTECODE-STRUCTURE-1 — The translator depends on kekrop-model and the JDK Class-File API and is neither a decompiler nor a runtime agent
- **kind:** info
- **depends:** FRAMEWORK-MODULES-1, BYTECODE-OPACITY-1

The module depends on `kekrop-model` and reads and writes class files through the JDK Class-File API (`java.lang.classfile`). It is the translator between bytecode and the model: it reads a `.class` into the model, writes the model back, and cheaply probes a `.class` for annotation names or declared methods. It is not a decompiler (BYTECODE-OPACITY-1) and not a runtime agent.
