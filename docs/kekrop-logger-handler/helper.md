### LOGGER-HANDLER-HELPER-1 — Every relocated <name>$original helper is private and keeps the original's static-ness
- **kind:** req

`@Loggable` must not widen the woven class's published API, so the helper is built with `AccessLevel.PRIVATE` and is emitted `ACC_PRIVATE` in the class file; a static original gets a static helper, an instance original an instance helper.

### LOGGER-HANDLER-HELPER-3 — LoggableHandler is the only handler that makes a relocated helper private
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-4

The framework-wide rule is that the engine enforces neither privacy nor a synthetic flag on a relocated helper (FRAMEWORK-OPACITY-4); the choice of a private helper is made in this handler.

### LOGGER-HANDLER-HELPER-5 — The narrowing leaves the body-coupled flags untouched
- **kind:** info
- **depends:** BYTECODE-RELOCATION-3, LOGGER-HANDLER-REJECTION-1

`kekrop-bytecode` rejects, fail-fast, a modelled header that disagrees with the copied body on `ACC_STATIC`, `ACC_ABSTRACT` or `ACC_NATIVE` (BYTECODE-RELOCATION-3). `PUBLIC` to `PRIVATE` touches none of them, the copy constructor carries the original's static-ness over, and a body-less original is rejected earlier (LOGGER-HANDLER-REJECTION-1).

### LOGGER-HANDLER-HELPER-6 — The helper is not marked ACC_SYNTHETIC
- **kind:** info
- **depends:** BYTECODE-RELOCATION-3

`KekropModifier` models Java language keywords, not raw bytecode flags, so it has no `SYNTHETIC` constant. `private` already removes the actual harm (API widening) and the `$original` suffix marks the method as generated. From the write side `ACC_SYNTHETIC` is an unmodelled flag that the copier carries over from the source, so nothing the handler declares could set it.
