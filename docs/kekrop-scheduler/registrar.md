### SCHEDULER-REGISTRAR-1 — Job registrars are a ServiceLoader SPI whose providers all contribute to one shared builder
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1

`KekropJobRegistrar` implementations are discovered through `ServiceLoader` over the context class loader, like the web route registrars. Every discovered provider contributes its job descriptors to the same `KekropJobBuilder`, passed to its `register` method as an argument and filled by `KekropJobBuilder#job`; there is no static registry. A generated registrar and a hand-written one are treated alike.

### SCHEDULER-REGISTRAR-2 — A job descriptor carries the job id, the schedule values and a Runnable
- **kind:** req
- **depends:** SCHEDULER-REGISTRAR-1, SCHEDULER-ANNOTATION-1

The job id has the form `<declaring class binary name>#<method name>`; a nested class yields `Outer$Inner#method`. The schedule values are the five members of `@Every` (SCHEDULER-ANNOTATION-1). The `Runnable` is what a run executes; for a generated registrar it invokes the annotated static method.

### SCHEDULER-REGISTRAR-3 — The registrar takes the builder as an argument so the scheduler holds no hidden static state
- **kind:** info
- **depends:** SCHEDULER-REGISTRAR-1, WEB-CORE-REGISTRAR-2

The scheduler module is a per-lifecycle instance, so descriptors are collected into a builder it owns and not into a static registry, for the reason given in WEB-CORE-REGISTRAR-2.
