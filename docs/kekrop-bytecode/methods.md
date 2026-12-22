### BYTECODE-METHODS-1 — A method maps to a method with its descriptor, generics, throws and annotations
- **kind:** req
- **depends:** BYTECODE-TYPES-1, BYTECODE-METHODS-7, BYTECODE-GENERICS-7, BYTECODE-ANNOTATIONS-1

`KekropPlainMethod` maps to a `MethodModel` of the class file: `getName()` to the method name; `getParameterList()` plus `getReturnType()` to the descriptor `(args)ret` (the model's parameter names are not read from or written to a `MethodParameters` attribute, BYTECODE-METHODS-7); type parameters and generic parameter or return types to the `Signature` attribute (BYTECODE-GENERICS-7); `getThrowableList()` to the `Exceptions` attribute in internal names; parameter annotations to the runtime (in)visible parameter-annotation attributes (BYTECODE-ANNOTATIONS-1). Modifiers decode in `AccessContext.METHOD`, where the overloaded `0x0040` and `0x0080` bits are the `BRIDGE` and `VARARGS` drops, not `VOLATILE` and `TRANSIENT`.

### BYTECODE-METHODS-2 — Constructors map to <init>, static initializers to <clinit>, and instance-initializer blocks have no bytecode member
- **kind:** info
- **depends:** BYTECODE-METHODS-1, BYTECODE-GAPS-2, BYTECODE-OPACITY-1, BYTECODE-LOWERING-1

The subtypes are `KekropPlainMethod`, `KekropConstructor` (`<init>`), `KekropStaticInitializer` (`<clinit>`), `KekropInstanceInitializer` and `KekropAnnotationMethod`. javac merges instance-initializer blocks into the constructors, so they have no standalone bytecode member while the model keeps them separate (BYTECODE-GAPS-2). The body layer is covered by BYTECODE-OPACITY-1 and BYTECODE-LOWERING-1.

### BYTECODE-METHODS-3 — Abstract and native methods are written without a Code attribute and read with their signature
- **kind:** req

Methods that carry no `Code` attribute (`ABSTRACT`, and `NATIVE` where relevant) map to descriptor, throws, modifiers, method annotations and parameter annotations. `MethodEmitter` writes an `ABSTRACT`/`NATIVE` method body-less; the carriers are `KekropInterface`, an abstract `KekropPlainClass`and a `KekropRecord`.

### BYTECODE-METHODS-4 — Annotation-type member methods round-trip with their default value
- **kind:** req
- **depends:** BYTECODE-ANNOTATIONS-2

`KekropAnnotationMethod` members of a `KekropAnnotationClass` (read from the `MethodModel`s of the annotation type) map by element name, return type (descriptor `()ret`, restricted to the JLS element types), the element's own annotations, and the default value through the `AnnotationDefault` attribute and `getDefaultValue()`. The attribute holds one unnamed `AnnotationValue`, mapped to a single `KekropAnnotationParameter` decoded and emitted with the same element rules as named annotation parameters, inheriting their caveats (a one-element array collapses to a scalar, an empty array gets the sentinel component type).

### BYTECODE-METHODS-5 — A method without Code is the only shape the structural layer emits by itself, because a concrete method must have Code
- **kind:** info
- **depends:** BYTECODE-METHODS-3, BYTECODE-OPACITY-1

A method that is neither `ACC_ABSTRACT` nor `ACC_NATIVE` must have a `Code` attribute (JVMS §4.7.3). Concrete bodies are the behavioural layer (BYTECODE-OPACITY-1), so the structural layer invents no placeholder body. An annotation element is in bytecode an `ABSTRACT` zero-argument interface method with no `Code`, which is why it is purely structural.

### BYTECODE-METHODS-6 — The read host picks the method builder by the class kind
- **kind:** info
- **depends:** BYTECODE-METHODS-4

An annotation type carries `ACC_ANNOTATION`, so the read host builds `KekropAnnotationMethod` for it, while `KekropInterface` and an abstract `KekropPlainClass` produce `KekropPlainMethod`. Annotation elements have no parameters and no `throws` (the builder reflects the JLS restriction), so the parameter and `exceptions[]` machinery is unused for them.

### BYTECODE-METHODS-7 — read names every method and constructor parameter arg followed by its position, and source names do not reach the model
- **kind:** req
- **depends:** BYTECODE-METHODS-1, LOGGER-HANDLER-ARGUMENTS-4, BYTECODE-GAPS-2

The `MethodParameters` attribute is not read into the model. `MethodModelVisitor` and `ClassModelVisitor#buildOpaqueConstructors` build each parameter by its position and name it `arg<position>` (`arg0`, `arg1`, ...), also for a class compiled with `-parameters`; no parameter name of the model is written. A user's source parameter name therefore never reaches the model, and handlers (for example `@Loggable`, LOGGER-HANDLER-ARGUMENTS-4) see `arg<N>`. The written class still has the original's attribute (BYTECODE-GAPS-2).
