### LOGGER-HANDLER-ARGUMENTS-1 — With args on, the entry call carries the parameter names and the parameter values in declaration order
- **kind:** req
- **depends:** LOGGER-HANDLER-CALLS-1, LOGGER-HANDLER-ARGUMENTS-5, BYTECODE-OPERATORS-4

`argNames` is a `String[]` initializer of the parameter-name literals and `argValues` an `Object[]` initializer of the parameters, both in declaration order. Each primitive-typed parameter is boxed to `Object` through an `(Object)` cast, which `kekrop-bytecode` lowers to `Wrapper.valueOf` (BYTECODE-OPERATORS-4); a reference parameter is forwarded as it is. The names are those the model carries (LOGGER-HANDLER-ARGUMENTS-5).

### LOGGER-HANDLER-ARGUMENTS-2 — With args off, both arrays of the entry call are the null literal
- **kind:** req
- **depends:** LOGGER-HANDLER-CALLS-1, LOGGER-MESSAGE-2

`logEntry` then logs the bare `<label> invoked` text (LOGGER-MESSAGE-2).

### LOGGER-HANDLER-ARGUMENTS-3 — A method without parameters gets the sized empty arrays new String[0] and new Object[0]
- **kind:** req
- **depends:** LOGGER-HANDLER-ARGUMENTS-1, BYTECODE-CREATION-2

The initializer form `new String[]{}` is not a legal empty-array node in `kekrop-bytecode`: an array creation needs a dimension or a non-empty initializer (BYTECODE-CREATION-2). So `args = true` on a no-argument method logs `Args: []`.

### LOGGER-HANDLER-ARGUMENTS-4 — In a real woven class args = true logs positional names arg0, arg1 and so on, never the source names
- **kind:** req
- **depends:** LOGGER-HANDLER-ARGUMENTS-5, LOGGER-MESSAGE-3

`greet(String name)` logs `arg0=World`, not `name=World`; `addStatic(int a, int b)` logs `arg0=2, arg1=3`. The positions still prove the argument-forwarding order.

### LOGGER-HANDLER-ARGUMENTS-5 — Positional names are the honest contract of the model the handler reads, and no handler change can alter them
- **kind:** info
- **depends:** BYTECODE-METHODS-7

The read side of `kekrop-bytecode` deliberately does not read the `MethodParameters` attribute and always synthesizes `"arg" + position` when it builds a method (and a constructor) from bytecode, so compiling the user's project with `-parameters` does not help. The handler faithfully logs the names the model carries.
