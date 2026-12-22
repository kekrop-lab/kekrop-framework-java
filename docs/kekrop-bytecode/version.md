### BYTECODE-VERSION-1 — A re-emitted class keeps the major and minor version of its original bytes, and a class written without original bytes is written at major 69
- **kind:** req

The model carries no class-file version. When `write` is given the original bytes, the output carries the major and minor version of those bytes, whatever the class kind. A class written without original bytes (one created by a handler) is written at major 69 (Java 25), minor 0.

### BYTECODE-VERSION-2 — A re-emit is not guaranteed byte-identical to its input
- **kind:** info
- **depends:** BYTECODE-VERSION-1, BYTECODE-OPACITY-5, BYTECODE-GAPS-2

The version is kept (BYTECODE-VERSION-1), but the structure is regenerated from the model and unmodelled attributes other than the carried-over ones are dropped (BYTECODE-GAPS-2), so `write(read(bytes))` need not equal `bytes`. The structural oracle is model equality, not byte identity; only the `Code` of a passed-through opaque body is byte-identical (BYTECODE-OPACITY-5).

### BYTECODE-VERSION-3 — The version of the classes the build reads and the version of the classes it writes are two independent axes
- **kind:** info
- **depends:** BYTECODE-VERSION-1

The emitted class-file version follows BYTECODE-VERSION-1 and is unaffected by the version of any class the build reads, such as a JDK class handed to the external-call resolver. What the reader accepts is bounded by the class-file versions the running JDK's Class-File API supports.

### BYTECODE-GAPS-2 — A write with original bytes carries over source and nesting attributes, deprecation and varargs marks and parameter names, and nothing else unmodelled
- **kind:** req
- **depends:** BYTECODE-VERSION-1, BYTECODE-NESTING-5, BYTECODE-NESTING-6

The model has no field for the class-file version (BYTECODE-VERSION-1), `SourceFile`, `SourceDebugExtension`, the nesting attributes, `ACC_VARARGS`, `Deprecated`, `MethodParameters` or debug attributes. A write given the original bytes carries over `SourceFile` and `SourceDebugExtension`, so stack traces show `<Source>.java:<line>`; `NestHost` and `NestMembers` by BYTECODE-NESTING-5; `EnclosingMethod` and the referenced `InnerClasses` entries by BYTECODE-NESTING-6; the class's `Deprecated`; a field's `Deprecated`, matched by name and descriptor; and, matched the same way, the `ACC_VARARGS`, `Deprecated` and `MethodParameters` of a method or constructor, whether copied, regenerated or a wrapper. A member without such an original gets none from this rule. Other method debug attributes survive only inside a verbatim body copy. Every other unmodelled attribute is dropped, as it could contradict what a handler changed. A write without original bytes adds none of these.

### BYTECODE-VERSION-7 — The build JDK is not pinned to an older JDK
- **kind:** info
- **depends:** BYTECODE-VERSION-3

The build is not pinned to an older JDK via toolchains: the class-file versions the build can read are those of the running JDK's Class-File API (BYTECODE-VERSION-3), and an older pinned JDK would hide a failure that a framework user on a newer JDK still hits.
