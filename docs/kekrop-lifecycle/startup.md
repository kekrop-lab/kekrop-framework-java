### LIFECYCLE-STARTUP-1 — KekropLifecycle.start runs discovery, ordering, the settings log, the init pass and the started pass in one fixed sequence
- **kind:** req
- **depends:** LIFECYCLE-DISCOVERY-1, LIFECYCLE-ORDERING-3, LIFECYCLE-CONFIGLOG-1, LIFECYCLE-RUNNING-1, LIFECYCLE-STARTUP-22

`start(classLoader, registry)`: (1) discover every module with `KekropModuleLoader.load`; (2) order them into a `KekropModuleChain`, so a cycle, a duplicate class or a malformed module fails before any `init`; (3) log the effective settings (LIFECYCLE-CONFIGLOG-1); (4) log the resolved set and the startup order; (5) `init` each module in order against a registry carrying the application's entries plus a `KekropRunningModules` view (LIFECYCLE-RUNNING-1); (6) run `started()` on each in a second pass; (7) return a `KekropLifecycleHandle`, whose shutdown stops and then shuts the modules down (LIFECYCLE-STARTUP-22).

### LIFECYCLE-STARTUP-19 — The lifecycle is a service, never a mandatory path
- **kind:** info
- **depends:** LIFECYCLE-STARTUP-1, LIFECYCLE-STARTUP-4, LIFECYCLE-LOGGING-1

An application that never calls `start` composes its modules by hand exactly as before. `start` logs through `KekropLogger` and takes no log argument (LIFECYCLE-LOGGING-1); the shrunk-`main` convenience is LIFECYCLE-STARTUP-4.

### LIFECYCLE-STARTUP-2 — start initializes every module in the derived order and the handle reports that startup order
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1

`KekropLifecycle` calls `init` on each module in the derived order and returns a `KekropLifecycleHandle` whose `startupOrder()` is exactly that list.

### LIFECYCLE-STARTUP-3 — start with an explicit class loader and registry discovers, orders and logs the modules through KekropLogger
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1, LIFECYCLE-DISCOVERY-1, LIFECYCLE-LOGGING-1

`start(classLoader, registry)` discovers the modules registered on that class loader and returns a handle whose `startupOrder()` contains them; the resolved set and the startup order are logged through `KekropLogger` (LIFECYCLE-LOGGING-1).

### LIFECYCLE-STARTUP-4 — start with no arguments uses the context class loader and an empty registry
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1

`start()` resolves `Thread.currentThread().getContextClassLoader()` and an empty `KekropModuleRegistry`, then delegates to the explicit overload. The fully explicit overloads stay supported for tests and non-standard setups; this one only stops making the two arguments mandatory for the common case.

### LIFECYCLE-STARTUP-5 — The resolved module set and the startup order are always logged
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1

The lifecycle writes, unconditionally and before the first `init`, one info line naming "Resolved" and the module ids and one naming "Startup order" and the ids. There is no allow-list and no verbose flag: these lines make an unexpected participant visible even when startup succeeds.

### LIFECYCLE-STARTUP-6 — started runs in a second pass over the same order, only after every init has succeeded
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-2, LIFECYCLE-MODULE-3, LIFECYCLE-MODULE-5

Every module's `init` completes before the first `started()` runs, and `started()` runs in the same order as `init`, never reversed and never interleaved module by module. It closes the "come up only after every module is up" window without any module naming another in `after()`, which would force a dependency between two modules that must not know each other (LIFECYCLE-MODULE-5).

### LIFECYCLE-STARTUP-7 — A failed init aborts the startup with a KekropLifecycleException naming the module and keeping the original failure as cause
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-2, LIFECYCLE-EXCEPTION-1

When a module's `init` throws, the lifecycle throws a `KekropLifecycleException` whose message contains the failing module's id in quotes and whose cause is the original exception; no later module is initialized.

### LIFECYCLE-STARTUP-8 — A failed init rolls back the already-initialized modules in reverse order, but not the failing module
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-7

A startup that never succeeded must not leave a resource behind. Every module whose `init` completed gets `shutdown()` in reverse of the startup order; the module whose `init` threw is not rolled back, because its `init` never completed.

### LIFECYCLE-STARTUP-9 — A failed started is treated like a failed init and the failing module is rolled back too
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-6, LIFECYCLE-STARTUP-8, LIFECYCLE-STARTUP-24

When a module's `started()` throws, the lifecycle throws a `KekropLifecycleException` naming that module and keeping the original exception as cause. The rollback set is every module the init pass initialized, which is the whole order once `started()` begins; the failing module is included because its `init` did succeed and skipping its cleanup would leave what `init` acquired behind. The `started()` of later modules never runs. The rollback set gets `stopping()` and then `shutdown()` (LIFECYCLE-STARTUP-24).

### LIFECYCLE-STARTUP-10 — A failure during rollback is suppressed, logged and never replaces the original cause
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-8

When a module's `shutdown()` throws during rollback, the rollback continues with the remaining modules; the exception is attached to the thrown `KekropLifecycleException` via `addSuppressed` and also logged as a warning ("Rollback of module '<id>' failed: ..."). The original `init` or `started()` failure stays the cause, for a failed `init` and a failed `started()` alike.

### LIFECYCLE-STARTUP-11 — Only a RuntimeException from init or started triggers the rollback
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-8

`KekropLifecycle` catches `RuntimeException` around `init` and `started()`; an `Error` thrown there propagates as it is, without a rollback and without being wrapped.

### LIFECYCLE-STARTUP-12 — The handle's shutdown drives the startup order in reverse
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-2, LIFECYCLE-STARTUP-22

`KekropLifecycleHandle#shutdown()` calls `shutdown()` on every module from the last to the first of its startup order, after the stop pass of LIFECYCLE-STARTUP-22, so the application never hand-writes a second shutdown order.

### LIFECYCLE-STARTUP-13 — The handle's shutdown is fail-fast and does not aggregate failures
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-12, LIFECYCLE-STARTUP-23

A module's `shutdown()` throwing during `KekropLifecycleHandle#shutdown()` propagates as thrown at once, and the modules earlier in the startup order are not shut down. Unlike rollback, there is no `addSuppressed` accumulation. This holds for the `shutdown()` pass only; a throwing `stopping()` is the case of LIFECYCLE-STARTUP-23.

### LIFECYCLE-STARTUP-14 — Rollback and ordinary shutdown are deliberately asymmetric
- **kind:** info
- **depends:** LIFECYCLE-STARTUP-8, LIFECYCLE-STARTUP-13

Rollback exists to undo a startup that never succeeded, so it never leaves a later module's resource behind: accumulating failures and continuing is the whole point. An ordinary shutdown tears down a run that genuinely started and is the startup order reversed, with no aggregation contract for `shutdown()`; its stop pass tolerates a failing `stopping()` only so that the `shutdown()` pass, which releases resources, still runs.

### LIFECYCLE-STARTUP-18 — The lifecycle's log lines have a fixed wording, including the failure message that names the pass
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-7, LIFECYCLE-STARTUP-5, LIFECYCLE-STARTUP-12

The resolved-set and order lines are `Resolved <n> module(s): [ids]` and `Startup order: [ids]`; the handle logs "Stopping module '<id>'." before each `stopping()` and "Shutting down module '<id>'." before each `shutdown()`. The failure message reads "Module '<id>' (<class>) failed to initialize|start; no other module had started yet." or "...; rolling back <n> already-initialized module(s) in reverse order.", and is logged as a warning before the rollback begins; each rolled-back module logs "Rolled back module '<id>'.". The rollback's stop pass logs no "Stopping module" line, only the warning of a failed `stopping()`.

### LIFECYCLE-STARTUP-20 — Startup refuses missing arguments before discovering any module
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-1, LIFECYCLE-STARTUP-4

A start call that lacks a class loader or a registry is refused before any module is discovered, so the lifecycle never runs on partial input. The exact exception and message are the contract of the start methods.

### LIFECYCLE-STARTUP-21 — A repeated shutdown shuts every module down again
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-2, LIFECYCLE-STARTUP-12, LIFECYCLE-STARTUP-13

The handle keeps no state about a shutdown: a second shutdown call runs the stop pass and the shutdown pass over every module again, in the same reverse order and with the same behaviour on failure.

### LIFECYCLE-STARTUP-22 — The handle's shutdown runs stopping() on every module before any shutdown(), both passes in reverse startup order
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-12, LIFECYCLE-MODULE-3

`KekropLifecycleHandle#shutdown()` first calls `stopping()` on every module from the last to the first of the startup order, then calls `shutdown()` on every module from the last to the first. No `shutdown()` runs before every `stopping()` has returned, so a module that must not know another is still stopped before that module releases its resources.

### LIFECYCLE-STARTUP-23 — A stopping() that throws is logged as a warning and neither ends the stop pass nor prevents the shutdown pass
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-22, LIFECYCLE-STARTUP-13, LIFECYCLE-STARTUP-11

When a module's `stopping()` throws a `RuntimeException` during `KekropLifecycleHandle#shutdown()`, the handle logs a warning naming the module and continues with the `stopping()` of the remaining modules; the `shutdown()` pass then still runs, so resources are released. Only a `RuntimeException` is caught, as in LIFECYCLE-STARTUP-11: an `Error` thrown by `stopping()` propagates as it is, without being wrapped, and the stop pass ends. The caught exception is not rethrown by the stop pass.

### LIFECYCLE-STARTUP-24 — Rollback after a failed started() runs stopping() and then shutdown() over the rollback set in reverse order
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-9, LIFECYCLE-STARTUP-10, LIFECYCLE-STARTUP-22

After a failed `started()`, the rollback calls `stopping()` on every module of the rollback set from the last to the first, and only then `shutdown()` on every module in the same order. A failure of either call is handled as in LIFECYCLE-STARTUP-10: the rollback continues, the exception is attached to the thrown `KekropLifecycleException` via `addSuppressed` and logged as a warning naming the module, and the original `started()` failure stays the cause.

### LIFECYCLE-STARTUP-25 — Rollback after a failed init calls no stopping()
- **kind:** req
- **depends:** LIFECYCLE-STARTUP-8, LIFECYCLE-STARTUP-24

When the startup fails in an `init`, no `started()` has run on any module, so the rollback calls only `shutdown()` on the initialized modules, as in LIFECYCLE-STARTUP-8, and calls no `stopping()`.
