### LOGGER-HANDLER-REJECTION-1 — A @Loggable abstract method is rejected with an IllegalStateException before anything is relocated
- **kind:** req

The message names the class and the method, says the method is declared `abstract`, and tells the author to remove `@Loggable`. The guard runs before `relocateBodyToHelper`, so the reject path relocates nothing and adds no helper.

### LOGGER-HANDLER-REJECTION-2 — A @Loggable native method is rejected with an IllegalStateException before anything is relocated
- **kind:** req

Same message and same position as for an abstract method, naming `native`.

### LOGGER-HANDLER-REJECTION-3 — @Loggable on a constructor is closed by construction, so the handler has no diagnostic for it
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-7, LOGGER-ANNOTATION-2

Two independent grounds: `@Loggable` is `@Target(METHOD)`, so placing it on a constructor is a javac error in the user's own project, and `MethodTrigger.method()` is typed `KekropPlainMethod` while a constructor is a separate model type (`KekropConstructor`). A runtime check would be unreachable code guarding an unrepresentable state.

### LOGGER-HANDLER-REJECTION-4 — Without the guard an abstract or native method fails badly in its own way
- **kind:** info
- **depends:** LOGGER-HANDLER-REJECTION-1, LOGGER-HANDLER-REJECTION-2

An `abstract` method would fail with an opaque model error naming neither `@Loggable` nor the cause, after the original was removed (a half-mutated class). A `native` method would fail silently: its generated body is discarded and a stray `native foo$original` remains.

### LOGGER-HANDLER-REJECTION-5 — A self-recursive `@Loggable` method logs once per recursion level
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-8, ENGINE-RELOCATION-10

The moved body calls the original name, which is the wrapper, so every recursive call is logged. This is intended: every call is an execution of the method and every entry into it is wrapped (FRAMEWORK-OPACITY-8, ENGINE-RELOCATION-10).

### LOGGER-HANDLER-REJECTION-6 — Overloaded @Loggable methods each get their own helper, and a clashing helper name is rejected
- **kind:** req
- **depends:** LOGGER-HANDLER-HELPER-1, ENGINE-RELOCATION-3

The helper is named `<name>$original` and keeps the original's parameter list, so overloads of one name get distinct helpers. A class that already declares a method `<name>$original` with that parameter list is rejected by the engine's collision guard (ENGINE-RELOCATION-3) before anything is mutated.
