### ENGINE-UNMODELLED-1 — A trigger annotation on a concrete member of an interface, an enum or an annotation type fails the build
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-1, BYTECODE-OPACITY-4, BYTECODE-PROBES-9

When a concrete method or constructor of an interface, an enum or an annotation type carries an annotation whose type is `@KekropTrigger`-marked (recognized as ENGINE-DIAGNOSTIC-1 recognizes it: by the marker's literal name, the annotation type resolved through the run's class loader and never classloaded), the run fails with an `EngineException` naming the class, the member and the annotation fully qualified name, and saying that such members are not supported. The run stops at the first offending member found. The rule holds for every trigger annotation, a scheduler one and a logging one alike.

### ENGINE-UNMODELLED-2 — The check runs over every scanned class, whether or not a handler is loaded for the annotation
- **kind:** req
- **depends:** ENGINE-UNMODELLED-1, ENGINE-PREFILTER-2, ENGINE-PREFILTER-6, ENGINE-DIAGNOSTIC-2

The check is made at the scan stage of each class, before the pre-filter decides whether the class is selected. A class that no handler selects is checked as well, and a trigger annotation that no loaded handler owns (ENGINE-DIAGNOSTIC-2) fails the build on such a member. A class malformed below the probe level fails as ENGINE-PREFILTER-6 states.

### ENGINE-UNMODELLED-3 — A non-trigger annotation or a trigger type absent from the classpath on such a member is ignored
- **kind:** req
- **depends:** ENGINE-UNMODELLED-1, ENGINE-DIAGNOSTIC-4, ENGINE-DIAGNOSTIC-6

An annotation on such a member whose type is not `@KekropTrigger`-marked does not fail the build. Neither does an annotation whose type is not served by the run's class loader (ENGINE-DIAGNOSTIC-4) or whose type cannot be read (ENGINE-DIAGNOSTIC-6): both are read as "not a trigger" and nothing is logged.

### ENGINE-UNMODELLED-4 — The check covers only the members the model does not represent
- **kind:** req
- **depends:** ENGINE-UNMODELLED-1, BYTECODE-METHODS-3, BYTECODE-OPACITY-4

An abstract method of an interface, and a method, constructor or field of a plain class or a record, are modelled and reach the handlers, so a trigger annotation on them is handled or diagnosed as usual and never fails the build through this rule.

### ENGINE-UNMODELLED-5 — Such a member is reported rather than modelled so that a trigger is never silently dropped
- **kind:** info
- **depends:** ENGINE-UNMODELLED-1, BYTECODE-OPACITY-4

The model reader does not represent these members (BYTECODE-OPACITY-4), so no handler can see a trigger annotation placed on one, and the member would silently do nothing at run time. The engine fails the build instead of modelling the member.
