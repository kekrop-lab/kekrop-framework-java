### WEB-HANDLER-PAGEQUERY-1 — A route parameter that is or extends PageQuery gets a generated range check in the route method's validation stage
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-3, WEB-PAGE-3

A `@QueryGroup` route parameter whose type is `org.kekrop.web.PageQuery`, or extends it directly or transitively (`RouteTableBuilder.isPageQueryGroup`, the same `extends` walk as member gathering), gets one extra generated call before the route method runs: `PageQueryValidator.collectViolations` over the group's `page()` and `size()` and the live, request-scoped `KekropWebConfig.pageSizeMax()` read from `request.config()`. A failing range never reaches the route method. It is not a build-time question: `page()` and `size()` are ordinary lazy accessors over the request's raw text.

### WEB-HANDLER-PAGEQUERY-2 — The PageQuery check is scoped to the route method's own parameters and never applies to an interceptor's before parameters
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-CONNECT-9

A `PageQuery` bound by an interceptor's `before(...)` is validated like any other group of that interceptor (members only), without the range check, on HTTP and on connect (WEB-HANDLER-CONNECT-9).

### WEB-HANDLER-PAGEQUERY-3 — PageQuery used directly is implemented in the consuming route class's package, once per package
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-GROUPS-2, WEB-HANDLER-GROUPWIRING-1

`PageQuery` ships in the `kekrop-web` jar, in the package `org.kekrop.web` this build does not compile, so the implementation is never generated into that package. `GroupImplementationGenerator.consumerImplementationQName` places it in the package of the route class using it, with the `KekropImpl` suffix, one per package: two route classes in the same package share it. A consumer group that `extends PageQuery` needs nothing more, because the extending interface is in the build and its own handler dispatch already creates its implementation with the inherited members (WEB-HANDLER-GROUPWIRING-1).

### WEB-HANDLER-PAGEQUERY-4 — A library interface is never entered by the engine, so no owning handler would run for it
- **kind:** info
- **depends:** WEB-HANDLER-PAGEQUERY-3, ENGINE-NEIGHBOR-14

The engine dispatches a handler only on a class it entered, and a dependency-jar class is reached only as a read-only classpath neighbor (ENGINE-NEIGHBOR-14). Used directly as a route parameter type, `PageQuery` would therefore get no implementation at all.

### WEB-HANDLER-PAGEQUERY-5 — A library interface is detected by the fail-fast of Context.editNeighbor, with no new engine capability
- **kind:** info
- **depends:** WEB-HANDLER-PAGEQUERY-4, ENGINE-NEIGHBOR-14

`GroupImplementationGenerator.isLibraryInterface` reuses the documented fail-fast of `Context.editNeighbor` on a classpath-resolved neighbor (ENGINE-NEIGHBOR-14) instead of adding a `Context` method. The probe never mutates the returned builder, so it leaves the run's change tracking alone.

### WEB-HANDLER-PAGEQUERY-6 — The direct-use implementation is created idempotently and an in-build interface is unaffected
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-3

`resolveDirectUseImplementationQName`, the call site of `DispatcherGenerator` (and of `SocketDispatcherGenerator`), is the one place a library interface's implementation is created through `Context.createClass`, because no handler owns a class the build never entered. A second call in the same run for an already-created name reuses it through `Context.neighbor` and does not collide on the duplicate refusal. For an in-build interface `isLibraryInterface` answers `false` and the unchanged `implementationQName` is used.

### WEB-HANDLER-PAGEQUERY-7 — The range check adds to the request's one collected violation list and reports a non-number only as INVALID_VALUE
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-VALIDATION-1, WEB-PAGE-3

`PageQueryValidator.collectViolations` appends to the list of WEB-HANDLER-VALIDATION-1, so a bad enum and a bad `size` are one response. A `page` or `size` that is not a number is reported as `INVALID_VALUE` only, never also `OUT_OF_RANGE`. The problem code is `INVALID_PARAMETER` and every entry has `in: query`.

### WEB-HANDLER-PAGEQUERY-8 — The 422 detail is the fixed ParameterProblem text and validate(int, int, int) stays as the same rule over two resolved values
- **kind:** info
- **depends:** WEB-HANDLER-PAGEQUERY-7

`PageQueryValidator` builds no problem of its own on this path, so the `detail` is `ParameterProblem`'s fixed text; the per-value information lives in `errors`. `PageQueryValidator.validate(int, int, int)` is the same rule over two resolved values, answering the same code.
