### REFERENCE-HANDLER-DUPLICATE-1 — The handler performs no build-time duplicate-key check and the runtime load decides
- **kind:** info
- **depends:** REFERENCE-FAILURE-1

A key is whatever the enum's own `key()` returns, an opaque method body over constructor arguments, so it is not statically knowable in general. A check catching only some spellings would be a false assurance, and a wrong "duplicate" verdict would reject a valid build. The runtime load sees the real values across every module (REFERENCE-FAILURE-1).

### REFERENCE-HANDLER-DUPLICATE-2 — A key repeated by enums of two modules fails neither module's build
- **kind:** req
- **depends:** REFERENCE-HANDLER-DUPLICATE-1, REFERENCE-HANDLER-ENDTOEND-4

Each module builds on its own; only the application combining both fails, at load (REFERENCE-HANDLER-ENDTOEND-4).
