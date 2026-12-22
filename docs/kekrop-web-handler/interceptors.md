### WEB-HANDLER-INTERCEPTORS-1 — The interceptor of a marker is named by @Intercepts on the marker annotation's own declaration
- **kind:** req
- **depends:** WEB-INTERCEPTOR-4

A handler dispatched on a controller meets a marker annotation and resolves its interceptor through `Context.neighbor(marker qualified name)`, a single direct lookup of the one fact already in hand. The produced type `T` is read structurally from the `Interceptor<T>` generic-signature entry of the implementation (the interface itself is member-less), and `before(...)` is discovered by name like a route method's parameter list. The build fails when `@Intercepts` names no interceptor, names a class not resolvable as a concrete `Interceptor`, or the interceptor does not declare exactly one method named `before`.

### WEB-HANDLER-INTERCEPTORS-2 — A parameter annotation is an interceptor marker if and only if its declaration structurally resolves to @Intercepts
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-1, WEB-HANDLER-BINDING-1

`RouteTableBuilder.findInterceptorMarkerAnnotation` resolves each parameter annotation's own declaration and looks for `@Intercepts`, so the project's mandatory `@NotNull` on a group parameter is never mistaken for a marker. A parameter whose annotations resolve to no marker falls through to the "source cannot be determined" error of WEB-HANDLER-BINDING-1, whose message names `@Intercepts` as a possible cause; no dedicated "no @Intercepts" error exists because a marker returned by the method has already been confirmed to carry it.

### WEB-HANDLER-INTERCEPTORS-4 — Marker detection at class and method level is permissive
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-2

At class level an annotation the builder does not already use (`@Route`, `@Doc`) and at method level one it does not use (the seven verbs, `@Status`, `@Doc`) is checked for `@Intercepts`; one carrying none is simply not an interceptor usage and never a build error, because an error is defined only for the parameter placement.

### WEB-HANDLER-INTERCEPTORS-5 — A parameter whose declared type differs from the type its interceptor produces is a build error naming both
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-1

The check is made when the interceptor parameter is bound and the message names the parameter type, the interceptor and the produced type (or "unresolvable" when it cannot be read).

### WEB-HANDLER-INTERCEPTORS-6 — One marker is one interceptor invocation, however many placements it appears in
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-1, WEB-INTERCEPTOR-5

`RouteTableBuilder.resolveInterceptors` gathers class-level, method-level and parameter-level occurrences into one map keyed by the marker's qualified name, so `@Secured` on the class plus `@Secured User user` on one method resolve to the same `InterceptorApplication` and run once. `build` calls it for each route for its validation effect, and `DispatcherGenerator` calls it again to get the generation-ready ordering.

### WEB-HANDLER-INTERCEPTORS-7 — Interceptors run in the order of @Intercepts#after() over the route's own active set and a cycle is a build error
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-6, WEB-INTERCEPTOR-10

The order is Kahn's algorithm. An `after()` entry naming a marker not applicable to this route is vacuously satisfied (the `Intercepts#after()` contract), never a dependency and never resolved against the whole application's markers. A graph that cannot be fully ordered fails the build with "a cycle exists in the declared interceptor ordering".

### WEB-HANDLER-INTERCEPTORS-9 — Every applicable interceptor runs first, inside the same try block as the controller invocation
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-6, WEB-HANDLER-DISPATCHER-2, WEB-INTERCEPTOR-4

`DispatcherGenerator.buildInterceptorCalls` creates a fresh interceptor instance before the try (a plain `new`, assumed never to throw, as for the dispatcher and registrar instances) and calls `before(...)` inside it. Its arguments are bound with the same `buildBodyArgument` and `buildGroupArgument` helpers as the route method's, so a group or body parse failure, or a refusal thrown from `before(...)`, is caught like the route method's own.

### WEB-HANDLER-INTERCEPTORS-10 — The throwables of the interceptors and the route method are merged without duplicates and the automatic 400 catch covers both
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-9

Every interceptor's declared throwables are merged with the route method's, deduplicated by qualified name (two sources may declare the same type and that must not produce two catch clauses), and the automatic `KekropBadRequestException` catch fires when either the route method or any `before(...)` binds a group or body parameter.

### WEB-HANDLER-INTERCEPTORS-11 — Merged catch clauses are emitted most specific first
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-10

`DispatcherGenerator.orderThrowablesMostSpecificFirst` sorts the merged set by ancestry, walked through the `resolver` with the same walk as `RouteTableBuilder.resolveStatusCode`, and two throwables with no ancestry keep controller-then-interceptor order. The JVM takes the first assignable catch entry, so a broader supertype declared by another source would otherwise sit ahead of a subtype's clause, make it unreachable dead code, and map the subtype to the supertype's status. A subtype of the route's own declared exception thrown by an interceptor maps to its own status.

### WEB-HANDLER-INTERCEPTORS-12 — A produced value is stored in a local keyed by its marker and the parameter is bound from that local
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-9

A non-`void` result is stored into a fresh local variable keyed by the marker's qualified name; an unbound or `void` usage is called for its side effect or possible refusal and its result discarded (`StatementEmitter` pops a value-producing expression used as a statement). The route method's parameter loop binds a marker-annotated parameter from the recorded value and never invokes the interceptor again.

### WEB-HANDLER-INTERCEPTORS-13 — An interceptor's before method cannot declare an interceptor-marker parameter
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-9

`Interceptor` names exactly three legal parameter sources for `before(...)`: interface groups, `@Body` and `@ClientIp`; a nested marker is deliberately not a fourth. `DispatcherGenerator` throws `RouteTableException` when it finds one, instead of silently chaining interceptors in an order no design specified.

### WEB-HANDLER-INTERCEPTORS-14 — An interceptor marker works identically on a controller and on a socket class
- **kind:** info
- **depends:** WEB-HANDLER-INTERCEPTORS-6, WEB-HANDLER-CONNECT-2

The binding, ordering and produced-type rules are reused for the socket half (WEB-HANDLER-CONNECT-2), where the interceptor runs once at connect time.
