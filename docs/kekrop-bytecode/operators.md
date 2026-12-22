### BYTECODE-OPERATORS-1 — Binary arithmetic picks its opcode from the operator and the operand's category and never promotes implicitly
- **kind:** req
- **depends:** BYTECODE-CREATION-1, BYTECODE-CONSTRUCTORS-3

Opcode selection is `base(op) + categoryOffset`: the contiguous families `IADD`/`ISUB`/`IMUL`/`IDIV`/`IREM` and their `L`/`F`/`D` siblings sit at a fixed offset per numeric category, and one helper picks the opcode from the operator and the type-of-expression supplied by the pure helper `ExpressionTypes.descriptorOf`. Both operands must already share one numeric category; the writer never widens, and any promotion the source expresses is an explicit `CastExpression`. `new T(args)` (BYTECODE-CREATION-1) and the explicit constructor invocation (BYTECODE-CONSTRUCTORS-3) reuse this exact-match rule.

### BYTECODE-OPERATORS-2 — Unary operations lower without conditional jumps
- **kind:** req
- **depends:** BYTECODE-OPERATORS-1

`+` is a no-op; `-` is the `NEG` family (`INEG`/`LNEG`/`FNEG`/`DNEG`); `~` is `x ^ -1` via `XOR`; `!` is `b ^ 1` via `XOR`. `!` carries an int-category guard because `IXOR` is defined only over `int`, so a non-int operand fails fast rather than emit an invalid `XOR`.

### BYTECODE-OPERATORS-3 — A cast selects its instruction family by the source's computational category
- **kind:** req
- **depends:** BYTECODE-OPERATORS-1

`byte`, `char`, `short` and `boolean` all collapse to `int`, so a cast from any of them is a no-op, as is `int` to `int`; a reference target lowers to `CHECKCAST`. A cast to `boolean` fails fast permanently, being invalid in Java, so no lowering is ever correct.

### BYTECODE-OPERATORS-4 — Boxing and unboxing casts lower to the wrapper's valueOf and value method
- **kind:** req

A `CastExpression` between a primitive and its wrapper lowers to `Wrapper.valueOf(...)` (boxing) or `Wrapper.<type>Value()` (unboxing).

### BYTECODE-OPERATORS-5 — Narrowing a wide primitive to byte, char or short is a two-step cast
- **kind:** req

`long`, `float` or `double` to `byte`, `char` or `short` has no single instruction, so it is `L2I`/`F2I`/`D2I` then `I2B`/`I2C`/`I2S` (`narrowFromInt`).

### BYTECODE-OPERATORS-7 — Everything else that was fail-fast stays fail-fast by explicit choice
- **kind:** info
- **depends:** BYTECODE-FIELDS-6, BYTECODE-CALLS-2, BYTECODE-CREATION-12, BYTECODE-CREATION-11

Left fail-fast: cast to `boolean` (permanent); a static call with a receiver, or an instance call without one; a static field access without a `StaticClassReference` receiver; field initializers (BYTECODE-FIELDS-6); the pre-resolver external-invocation shape (BYTECODE-CALLS-2); anonymous-class bodies (BYTECODE-CREATION-12); `array.length` (BYTECODE-CREATION-11); and generally anything needing a new `kekrop-model` node.
