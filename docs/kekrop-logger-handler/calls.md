### LOGGER-HANDLER-CALLS-1 — The wrapper emits one structured entry call and one structured exit call on the injected logger
- **kind:** req
- **depends:** LOGGER-HANDLER-FIELD-1, LOGGER-MESSAGE-1

Entry: `Owner.logger.logEntry`, before the timer and the helper call. Exit: `Owner.logger.logExit`, after the helper call. The `LogLevel` argument is an enum literal and the label a string literal; the receiver is the static `logger` field qualified by the owner class.

### LOGGER-HANDLER-CALLS-2 — The wrapper builds no message text, because kekrop-bytecode has no String concatenation lowering
- **kind:** info
- **depends:** LOGGER-MESSAGE-1, BYTECODE-OPERATORS-1

A `BinaryOperationExpression(PLUS)` on `String` operands fails emission in `kekrop-bytecode` ("arithmetic requires a numeric operand, got descriptor 'Ljava/lang/String;'", BYTECODE-OPERATORS-1), so all message assembly lives in `KekropLogger` (LOGGER-MESSAGE-1).

### LOGGER-HANDLER-CALLS-3 — The generated wrapper contains no String concatenation and its only arithmetic is the elapsed-time subtraction
- **kind:** req
- **depends:** LOGGER-HANDLER-CALLS-2, LOGGER-MESSAGE-5

No `BinaryOperator.PLUS` node appears anywhere in the wrapper. The only numeric work done in bytecode is `System.nanoTime() - startTime`, a `long` `MINUS`; the nanoseconds-to-milliseconds division is done in `KekropLogger.logExit` (LOGGER-MESSAGE-5).

### LOGGER-HANDLER-CALLS-4 — The label is the owner's simple class name, a dot, the method name and "()"
- **kind:** req
- **depends:** LOGGER-HANDLER-CALLS-1

The simple name is the text after the last `.` or `$` of the owner's qualified name, so `com.example.Service#addStatic` gets `Service.addStatic()` and a nested `Outer$Inner` gets `Inner.addStatic()`. The label carries no parameter types.

### LOGGER-HANDLER-CALLS-5 — The wrapper reads args, duration, result and level from the annotation and uses the defaults for absent values
- **kind:** req
- **depends:** LOGGER-ANNOTATION-3

A parameter absent from the annotation's stored value map takes the default of LOGGER-ANNOTATION-3: `args` false, `duration` true, `result` false, `level` `INFO`. The level is passed as the `LogLevel` enum literal of the stored constant name.
