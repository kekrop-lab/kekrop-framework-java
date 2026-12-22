### WEB-HANDLER-HANDLERS-1 — Every Handler registered by the module claims a distinct annotation, and each verb handler runs the dispatcher generator and then the OpenAPI generator
- **kind:** req
- **depends:** ENGINE-CHAIN-4, WEB-HANDLER-GROUPWIRING-1

The module registers twelve `@AutoService(Handler.class)` handlers: `GetDispatcherHandler`, `PostDispatcherHandler`, `PutDispatcherHandler`, `PatchDispatcherHandler`, `DeleteDispatcherHandler`, `OptionsDispatcherHandler` and `HeadDispatcherHandler` for the seven verb annotations, `SocketDispatcherHandler` for `@Socket` and the four group handlers (WEB-HANDLER-GROUPWIRING-1). A verb handler calls `DispatcherGenerator.generate(ctx, verb)` first and `OpenApiFragmentGenerator.generate(ctx, verb)` second. Grouping the registered handlers by `handles()` leaves exactly one handler per annotation.

### WEB-HANDLER-HANDLERS-4 — If the OpenAPI generator throws after the dispatcher generator mutated its builders, nothing partial is written
- **kind:** info
- **depends:** ENGINE-RUN-7

`KekropEngine.run` runs every handler in one per-class dispatch loop and calls the write-back of classes and resources exactly once, only after that loop completes. An exception from either generator leaves `run()` before either write-back, so the mutated builders vanish with the aborted run, for every class the run touched.
