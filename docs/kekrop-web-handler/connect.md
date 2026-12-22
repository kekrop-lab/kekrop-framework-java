### WEB-HANDLER-CONNECT-1 — The dispatcher overrides onConnect only when the socket has a connect-time interceptor or a connect-time group of its own
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1

`SocketDispatcherGenerator.buildOnConnectMethod` generates `onConnect`, the connect-time entry point of `KekropSocketHandler`, when the class declares at least one applicable interceptor or any group bound at connect time. A socket with neither keeps the interface's default `onConnect`, which accepts with no produced values.

### WEB-HANDLER-CONNECT-2 — The connect-time interceptor set is the whole class's active set, resolved and ordered exactly once
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-1, WEB-HANDLER-INTERCEPTORS-7

`resolveConnectInterceptors` calls `RouteTableBuilder.resolveInterceptors` once per `@OnOpen`, `@OnMessage` and `@OnClose` callback, merges the results by marker qualified name with `putIfAbsent` (the first resolution of a repeated marker wins, the "one marker, one invocation" rule across callbacks), and then calls `orderInterceptors` exactly once over the merged set. An interceptor runs once for the connection and its value reaches every callback.

### WEB-HANDLER-CONNECT-3 — Ordering per callback alone could not be correct because an after entry outside a callback's own set is vacuously satisfied
- **kind:** info
- **depends:** WEB-HANDLER-CONNECT-2

A marker used only on `@OnClose` declaring `after()` on a marker used only on `@OnOpen` would see that dependency silently vanish if each callback's own ordering were trusted as final, so the ordering must run once over the union after every callback's markers are known.

### WEB-HANDLER-CONNECT-4 — A socket-side build error names the socket class and callback, not an HTTP-shaped route
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-2

The error-message site text of `resolveInterceptors` is an explicit argument, so these errors read "socket <class>#<callback>()". `RouteTableBuilder.routeSite` remains the one place the HTTP text "route ..." is assembled, and `DispatcherGenerator.orderThrowablesMostSpecificFirst` is reused for the merged catch ordering of `onConnect`. The errors cover an unresolvable marker, a produced/declared type mismatch and a cycle in `@Intercepts#after()`.

### WEB-HANDLER-CONNECT-5 — The produced-versus-declared type check is the socket generator's own
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-5

The HTTP check lives in the private `RouteTableBuilder.bindInterceptorParameter`, which the generator cannot call, so `resolveConnectInterceptors` re-checks the identical rule over the full merged set, naming the socket class and callback. It is the one exception to reusing the rules of WEB-HANDLER-INTERCEPTORS-5.

### WEB-HANDLER-CONNECT-6 — Interceptor parameters are a separate kind, and a connect-time before binds only a client address or a group
- **kind:** info
- **depends:** WEB-HANDLER-CONNECT-2

`ParamKind` has `INTERCEPTOR` in `classifyParameters`, checked before group resolution as `RouteTableBuilder.buildParameters` does, so both halves read alike. `BeforeParamBinding` is a smaller, separate shape (`@ClientIp` or a group interface only, with no `@Body`, message DTO or nested marker) because `onConnect` runs off the connect request alone, before the handshake completes. A `before(...)` parameter outside that surface fails the build with "cannot be bound at connect time".

### WEB-HANDLER-CONNECT-7 — The generated code only reads the interceptor values that the core writes into the connection before onOpen
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-2, WEB-HANDLER-SOCKET-8

`onConnect` returns the produced values inside `SocketConnectOutcome.Accepted`; `SocketDispatchHandler` (`kekrop-web-core`) is the one writer of `KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY` and attaches them before `onOpen` runs. The generated `onOpen`, `onMessage` and `onClose` each independently read that key, in a local tracked separately from the bindings-map local of WEB-HANDLER-SOCKET-8, and cast the value by marker qualified name, so the identity produced once at connect reaches an `@OnMessage` callback.

### WEB-HANDLER-CONNECT-8 — A declared connect-time refusal maps to a Refused outcome with the HTTP half's status resolution
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-2, WEB-HANDLER-ERRORCODES-1, WEB-HANDLER-ERRORCODES-3

The catch is the socket mirror of `buildMappedErrorBlock`, returning a `SocketConnectOutcome.Refused` record instead of writing on a response (the connect path has none; `kekrop-web-core` writes the handshake response off the outcome). It uses the same `resolveStatusCode` walk and catch ordering, and the `code` of WEB-HANDLER-ERRORCODES-3. A throwable resolving to 500 or to nothing gets no dedicated catch: `SocketDispatchHandler.connect` already maps whatever escapes to a generic 500. With no applicable catch no `try` is emitted, since `TryStatementBuilder` refuses to build one with zero catch clauses.

### WEB-HANDLER-CONNECT-9 — Connect-time bound values are validated per stage and a failure refuses the handshake with a collected 422 or the standard 404
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-3

The generated `onConnect` applies the bound-value validation contract (WEB-HANDLER-VALIDATION-3) in the order of the HTTP half. (1) Every path group, an interceptor's and the socket's own, answers `Refused(ParameterProblem.unresolvablePath(request.path()))`, a `404` with no violation detail, ahead of every interceptor. (2) Each connect-time interceptor's own query, header and cookie groups are validated right before its `before(...)`, one list per interceptor, with no `PageQuery` range check. (3) The socket's own groups, those bound by any `@OnOpen`, `@OnMessage` or `@OnClose` callback, are validated last in one list with the `PageQuery` range check merged in against the live `request.config().pageSizeMax()`. A non-empty list is `Refused(ParameterProblem.invalidParameter(list))`. It reuses the HTTP mechanism and emits the same calls, never a second derivation. "Every violation at once" holds per stage.

### WEB-HANDLER-CONNECT-10 — A refused connect never constructs a connection listener, so no callback runs
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-9

`SocketDispatchHandler.connect` answers a `Refused` outcome as an HTTP status on the handshake response, so `@OnOpen` and every later callback never run for it. That is why `onConnect` is the place for the validation: it is the only one where a refusal still costs no upgrade.

### WEB-HANDLER-CONNECT-11 — The groups are constructed again in onOpen for the callbacks and a clean connect cannot fail there
- **kind:** info
- **depends:** WEB-HANDLER-CONNECT-9

Constructing a group implementation has no failure mode and its accessors are pure functions of the raw values, so a connect that validated clean cannot fail in `onOpen`.

### WEB-HANDLER-CONNECT-12 — PageQuery used directly on a socket gets its implementation in the socket class's package
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-3, WEB-HANDLER-CONNECT-9

`SocketDispatcherGenerator` resolves each group's implementation through `GroupImplementationGenerator.resolveDirectUseImplementationQName` with the `@Socket` class's own package, so the implementation is generated once per package and shared with an HTTP controller of the same package. The name is carried on the generator's own `GroupInfo`, so `onConnect` and `onOpen` name the same class; an extension of `PageQuery` needs nothing more.

### WEB-HANDLER-CONNECT-13 — The 400 catches of onConnect remain only as a backstop for exceptions an interceptor throws itself
- **kind:** info
- **depends:** WEB-HANDLER-CONNECT-9, WEB-HANDLER-VALIDATION-9

The `KekropValueParseException` (`400 MALFORMED_REQUEST`) and `KekropBadRequestException` (`400`) catches stay for whatever an interceptor's `before(...)` throws itself, the backstop of WEB-HANDLER-VALIDATION-9: a bound group value is a collected `422`.
