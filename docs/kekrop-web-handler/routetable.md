### WEB-HANDLER-ROUTETABLE-1 — The route table builder is a plain function from an already-read set of classes to a validated RouteTable
- **kind:** info
- **depends:** WEB-HANDLER-ROUTETABLE-15, WEB-HANDLER-ROUTETABLE-16

The builder is not itself a `Handler`. It is the only whole-application entry point; a live engine run does not call it but reaches the same duplicate rule and the same `RouteTable.logTo` at run end (WEB-HANDLER-ROUTETABLE-15, WEB-HANDLER-ROUTETABLE-16).

### WEB-HANDLER-ROUTETABLE-2 — Live per-verb handlers reuse the finer-grained helpers of build and never call it, and finish the whole-set work at run end
- **kind:** info
- **depends:** WEB-HANDLER-ROUTETABLE-1, WEB-HANDLER-ROUTETABLE-15, WEB-HANDLER-ROUTETABLE-16

A live handler is dispatched on one controller and sees only the classes carrying its own verb annotation, so every check it runs per dispatch is scoped to one route, method or controller. It reuses the finer-grained helpers of `RouteTableBuilder` and resolves classes lazily through `Context::neighbor`, where `build` passes the preloaded `byQName::get`. A class the resolver cannot resolve contributes nothing further and is never guessed.
What a single dispatch cannot see, the whole module's route set, is handled at the end of the run through `Handler#runComplete(Context)`: the routes gathered from every verb handler's dispatches are checked for a cross-controller duplicate and printed once, with `build`'s own duplicate rule and `RouteTable.logTo`, not copies (WEB-HANDLER-ROUTETABLE-15, WEB-HANDLER-ROUTETABLE-16).

### WEB-HANDLER-ROUTETABLE-3 — A duplicate path and verb across the application is a build error
- **kind:** req
- **depends:** WEB-ROUTE-5

`RouteTableBuilder.build` throws `RouteTableException` ("duplicate route VERB path: declared by both A#m() and B#n()") when two routes share a verb and a path, including the case where two controllers declare it, and where the paths differ only in the names of their template segments (the positional duplicate key).

### WEB-HANDLER-ROUTETABLE-4 — A duplicate path and verb inside one controller is a build error in a live run
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-3, WEB-HANDLER-ROUTETABLE-15, WEB-HANDLER-ROUTETABLE-17, WEB-ROUTE-5

In a live run the check sits in `OpenApiFragmentGenerator`: two methods of one controller declaring the same path for the same verb fail the build with "duplicate route VERB path: declared twice by Controller#method()" as soon as the second occurrence is seen, with no end-of-run signal needed. A collision between two different controllers is not visible to a single verb dispatch: it is caught at the end of the run (WEB-HANDLER-ROUTETABLE-15), by `build` for a whole set handed to it directly (WEB-HANDLER-ROUTETABLE-3), and, between controllers of two different Maven modules, only at server start by `DuplicateRouteException` of `kekrop-web-core` (WEB-HANDLER-ROUTETABLE-17).

### WEB-HANDLER-ROUTETABLE-5 — A route handler method must be static
- **kind:** req

A non-static route method fails the build with "a route handler method must be static", from `RouteTableBuilder.checkHandlerMethodIsStatic`, which `DispatcherGenerator` also runs because it is the code that emits a static invocation. A controller is a routing table and is never instantiated, so a non-static method has no receiver codegen could supply.

### WEB-HANDLER-ROUTETABLE-6 — A mutable static field on a controller is a build error
- **kind:** req

`RouteTableBuilder.checkControllerFields` fails the build with "declares a mutable (non-final) static field" for a non-`final` static field of a controller. Static handler methods make instance state impossible but leave static state reachable, and a static field in a server is shared across every request thread.

### WEB-HANDLER-ROUTETABLE-7 — An instance field on a controller is a warning, not an error
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-6, WEB-HANDLER-DISPATCHER-4

An instance field of a controller is logged as a WARN through the engine log and the build succeeds: no static route method can reach it, so it is dead weight rather than a defect. The warning fires once per controller (WEB-HANDLER-DISPATCHER-4).

### WEB-HANDLER-ROUTETABLE-9 — A route returning only null must declare the return type nullable
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-8, WEB-HANDLER-OUTCOME-20

A method returning bare `Void` or `Response<Void>` without `@Nullable` on the method fails the build ("can only ever be null ... mark it @Nullable"); with `@Nullable` it is accepted. `Outcome<Void, R>` needs no `@Nullable` (WEB-HANDLER-OUTCOME-20). The check is purely structural, on the declared type: `Void` holds no instance but `null`. Whether a body ever returns null at runtime is not decidable, and stays a runtime rule (`@Nullable` with a `null` result answers 404, WEB-HANDLER-DISPATCHER-8).

### WEB-HANDLER-ROUTETABLE-10 — A Response return type must declare exactly one concrete type argument
- **kind:** req

`Response` with a number of type arguments other than one, `Response<?>` and `Response<Object>` each fail the build with a `RouteTableException` naming the method, because the response type is the contract of the route and a generic argument is mandatory.

### WEB-HANDLER-ROUTETABLE-11 — Two @Body parameters on one route are a build error
- **kind:** req

A route method with two `@Body` parameters fails the build, the error naming both parameters.

### WEB-HANDLER-ROUTETABLE-12 — A mandatory @Body on a body-less verb is a build error and any @Body on GET or HEAD is a warning
- **kind:** req

`GET`, `HEAD`, `DELETE` and `OPTIONS` are body-less: a `@Body` parameter without `@Nullable` on one of them fails the build, per verb occurrence (a method aliased under a body-less and a body-carrying verb is rejected for the first only). A `@Body` on `GET` or `HEAD` is additionally a WARN even with `@Nullable`, because a proxy may strip such a body and a browser `fetch` cannot send one.

### WEB-HANDLER-ROUTETABLE-13 — A verb annotation repeated on a method yields one route per occurrence
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-2

A verb annotation repeated on a method (read through its `@Repeatable` container, for example `Get$List`) yields one route per occurrence, each joined to the `@Route` prefix of the class.

### WEB-HANDLER-ROUTETABLE-14 — OPTIONS, HEAD and 405 are never build-time questions
- **kind:** info
- **depends:** WEB-HANDLER-ROUTETABLE-2, WEB-ROUTE-6

The automatic `OPTIONS` response, the `HEAD`-from-`GET` delegation and the `Allow` set of a 405 are resolved by the route table of `kekrop-web-core` once every registrar has registered. A consumer's registrars are discovered and merged only at server start, never at build time, so no build-time pass, whole-application or per verb, could resolve them.

### WEB-HANDLER-ROUTETABLE-15 — A live engine run checks the module's routes for a cross-controller duplicate at run end
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-3, WEB-HANDLER-ROUTETABLE-2

At the end of an engine run (`Handler#runComplete`), the routes gathered from every verb handler's dispatches are checked with the duplicate rule of `RouteTableBuilder` (WEB-HANDLER-ROUTETABLE-3, the positional duplicate key, so template segments differing only by name collide). Two controllers of one module declaring the same verb and path fail the build with the `RouteTableException` message "duplicate route VERB path: declared by both A#m() and B#n()", the same message `build` emits.

### WEB-HANDLER-ROUTETABLE-16 — A live engine run prints the module's whole route table once, at run end
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-1, WEB-HANDLER-ROUTETABLE-15

At run end the module's routes are printed once through `RouteTable.logTo` to the engine log (`Context#log()`), every route present, so that no route is invisible. A module with no controller prints nothing; a module with controllers prints the table even when the build is otherwise unremarkable.

### WEB-HANDLER-ROUTETABLE-17 — The routes gathered for the run-end check live exactly as long as one engine run, and a cross-module duplicate stays a startup error
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-15

The gathered routes are run-scoped state, never static mutable state: one JVM, the Maven build, runs many engine runs, and a route left by one module must never reach another, neither in the duplicate check nor in the table. A build sees only its own Maven module, so a duplicate between controllers of two different modules of one application is not seen by it and still surfaces only at server start as `DuplicateRouteException` of `kekrop-web-core`; this is a known limit of build-time analysis, not a defect.

### WEB-HANDLER-ROUTETABLE-18 — @ConditionalGet on a method that is not a @Get or @Head route, or whose return type is neither Response nor Outcome with a body type, fails the build
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-10, WEB-RESPONSE-16, WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-20

`@ConditionalGet` (WEB-RESPONSE-16) on a route method that is not `@Get` or `@Head`, and on a route method whose declared return type is neither `Response<T>` (WEB-HANDLER-ROUTETABLE-10) nor `Outcome<T, R>`, whose success outcome is answered as a `Response<T>` (WEB-HANDLER-OUTCOME-3), each fail the build with a `RouteTableException` naming the controller, the method and the rule that is broken. So does `@ConditionalGet` on a route returning `Outcome<Void, R>` (WEB-HANDLER-OUTCOME-20): a success without a body has no representation to compare.
