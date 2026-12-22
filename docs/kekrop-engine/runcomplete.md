### ENGINE-RUNCOMPLETE-1 — Per-class dispatch cannot notice a whole missing table, so the engine signals the end of the pass
- **kind:** info

A handler that needs a whole-build view, such as the database handler's forgotten-entry oracle, which diffs the change-log's expected schema against every `@Table` entity in the build, cannot get it from per-class dispatch. `Handler#handle(Context)` is dispatched per class, one at a time, with no accumulate-then-finalize hook, and `Context` has no listing of the classes in the pass (`listResourceNames` and `readResource` list non-class resources only). A per-class design can never notice an entity deleted outright, because nothing calls `handle()` for a class that no longer exists, which is exactly the destructive case the oracle exists to catch. The engine therefore signals the end of the pass.

### ENGINE-RUNCOMPLETE-2 — Handler.runComplete is a default no-op
- **kind:** info
- **depends:** ENGINE-RUNCOMPLETE-1, ENGINE-SPI-3

`runComplete` is a `default` method with an empty body, the same growth style `after()` established (ENGINE-SPI-3).

### ENGINE-RUNCOMPLETE-3 — runComplete is called once for every loaded handler in chain order
- **kind:** req
- **depends:** ENGINE-RUNCOMPLETE-2, FRAMEWORK-ORDERING-13

`KekropEngine.run` calls `runComplete` exactly once per handler in `HandlerChain.handlers()` order, the same topologically sorted order `handle()` runs in, so one handler may rely on an earlier handler's `runComplete` having run. It is called whether or not the handler matched any class this run.

### ENGINE-RUNCOMPLETE-4 — Output created or registered in runComplete is written back at the ordinary end of the run
- **kind:** req
- **depends:** ENGINE-RUNCOMPLETE-3, FRAMEWORK-ORDERING-13

A class created and a resource registered from `runComplete` through the same run-scoped world are written to disk at the ordinary end-of-run write-back. There is no second write-back pass, and a class created there is never re-walked by the finished per-class pass or re-offered to `handle(Context)`.

### ENGINE-RUNCOMPLETE-5 — currentClass and editClass fail fast during runComplete
- **kind:** req
- **depends:** ENGINE-RUNCOMPLETE-3, FRAMEWORK-ORDERING-13

During the run-complete phase `Context.currentClass()` and `editClass()` throw `IllegalStateException`, also in a run that processed at least one class, instead of silently returning the class the pass happened to visit last.

### ENGINE-RUNCOMPLETE-6 — triggeringMethods is empty during runComplete
- **kind:** req
- **depends:** ENGINE-RUNCOMPLETE-3, FRAMEWORK-ORDERING-13

`Context.triggeringMethods()` answers an empty list during the run-complete phase, for the same reason: it runs outside the per-class dispatch loop and carries no trigger of its own.

### ENGINE-RUNCOMPLETE-7 — The cursor is cleared before the run-complete phase and the existing guard is reused
- **kind:** info
- **depends:** ENGINE-RUNCOMPLETE-5

The engine clears the class cursor and the leftover triggers once, strictly after the per-class pass and before the first `runComplete`. The existing fail-fast for "no class entered yet" then fires for the current-class accessors in the run-complete phase, and its message names both causes.

### ENGINE-RUNCOMPLETE-8 — runComplete fires for every handler because a whole-build concern needs no trigger annotation
- **kind:** info
- **depends:** ENGINE-RUNCOMPLETE-1

This is the one deliberate departure from "declare `handles()`, get dispatched when it matches". A handler whose whole job is a whole-build concern, such as a database whose migration story is entirely change-log-driven with zero `@Table` entities anywhere, needs no unrelated annotation trigger merely to get a turn at run-complete time.

### ENGINE-RUNCOMPLETE-9 — runComplete runs once, with no second pass and no recursion
- **kind:** info
- **depends:** ENGINE-RUNCOMPLETE-3, FRAMEWORK-ORDERING-13

It sits in `KekropEngine.run` between the per-class loop and `emitRunSummary`, desugar and write-back. Anything `createClass`, `editNeighbor` or `registerResource` does from it joins the same world.
