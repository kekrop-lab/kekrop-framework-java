### LOGGER-HANDLER-FIELD-1 — The handler injects exactly one private static final KekropLogger field named logger into a plain class
- **kind:** req

The field is `private static final KekropLogger logger`, with no other modifier.

### LOGGER-HANDLER-FIELD-2 — The field is a blank final assigned only from a generated static initializer
- **kind:** req
- **depends:** LOGGER-HANDLER-FIELD-1

The field has no initial value. The class gets one generated static initializer, `PUBLIC` and `STATIC`, whose single statement assigns `Owner.logger` from `KekropLogger.getLogger(Owner.class)` through a static-field assignment (`putstatic`, legal on a `final` field because it is emitted from `<clinit>`).

### LOGGER-HANDLER-FIELD-3 — The logger field has no initial value because an initial value would be inert and contradictory
- **kind:** info
- **depends:** LOGGER-HANDLER-FIELD-2, BYTECODE-FIELDS-3

(1) An initial value would be inert: the write side of `kekrop-bytecode` emits an initial value only as a `ConstantValue` for a `static final` field with a compile-time literal, so a call such as `KekropLogger.getLogger(...)` is ignored and the field would be null at runtime. (2) It would be a second, contradictory source of truth: a model with both an initializer and a `<clinit>` assignment to one `static final` field describes a class `javac` rejects ("variable logger might already have been assigned").

### LOGGER-HANDLER-FIELD-5 — The handler edits plain classes only and leaves an interface, enum or record untouched
- **kind:** req

For any class builder that is not a `KekropPlainClassBuilder`, `handle` returns at once: no field, no initializer and no wrapper are added.

### LOGGER-HANDLER-FIELD-7 — The field and its initializer are injected once per class, however many members carry @Loggable
- **kind:** req
- **depends:** LOGGER-HANDLER-FIELD-1, ENGINE-DISPATCH-2

`handle` is called once per class even when `@Loggable` sits on several members, and the field and the initializer are added before the loop over the triggering methods, so there is no duplicate-field risk.

### LOGGER-HANDLER-FIELD-8 — A class that already declares a field named logger is rejected with an IllegalStateException before any mutation
- **kind:** req

The message names the class, the field `logger` and the fact that it collides with the static field `@Loggable` injects. The check precedes the first mutation. A `private static final Logger logger` is one of the commonest Java fields, so the conflict is likely; the handler derives no alternative name.

### LOGGER-HANDLER-FIELD-9 — A class that already declares a static initializer is rejected with an IllegalStateException
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-1

A class may declare only one `<clinit>`, so a second one would be invalid bytecode. The message names the class and says that weaving such a class is not supported. The check runs after the `logger` field was added to the builder and before any method is relocated or wrapped. An existing opaque static initializer is not merged into: its body cannot be edited (FRAMEWORK-OPACITY-1).
