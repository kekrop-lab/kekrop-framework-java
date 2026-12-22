### WEB-CORE-STRUCTURE-1 — The module owns the Jetty and Jackson dependencies and depends on kekrop-web, kekrop-lifecycle and kekrop-metrics
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-7, WEB-CORE-METRICS-1, FRAMEWORK-MODULES-3, LIFECYCLE-STRUCTURE-1, FRAMEWORK-MODULES-11, WEB-CORE-JSON-12

Compile dependencies: `kekrop-web` (the annotation and contract-type surface), `kekrop-lifecycle`, `kekrop-metrics` (WEB-CORE-METRICS-1), `kekrop-enum-code` (`@Code`, WEB-CORE-JSON-12), Jetty (`jetty-server`, `jetty-websocket-jetty-server` and `-api`, the native Jetty WebSocket API on the same Jetty 12 version, never `jakarta.websocket`, which would pull a second unrelated WebSocket stack) and `jackson-databind`, plus provided-scope IntelliJ annotations. Jetty and Jackson are declared here, never in `kekrop-web`, so `kekrop-web-handler` never drags them onto its build classpath. `kekrop-lifecycle`, `kekrop-metrics` and `kekrop-enum-code` are framework-internal leaves off the build-time spine (FRAMEWORK-MODULES-3), so the dependency direction still points downward. The module declares no logging dependency of its own: `KekropLogger` arrives through `kekrop-lifecycle` (LIFECYCLE-STRUCTURE-1). The rule is enforced by review of `kekrop-web-core/pom.xml`, not by a test.

### WEB-CORE-STRUCTURE-3 — kekrop-web-core must not depend on kekrop-database-core or any kekrop-database module
- **kind:** info
- **depends:** LIFECYCLE-STARTUP-6

The two boxed features stay mutually ignorant of each other. A module that needs to react to another module's presence uses the lifecycle SPI's own ordering (`started()`, LIFECYCLE-STARTUP-6), never a direct compile-time dependency between two otherwise unrelated boxed features. Enforced by review of the pom.

### WEB-CORE-STRUCTURE-5 — No Jetty type appears in a method signature of any class an application author can reach, except one documented nested class
- **kind:** req
- **depends:** WEB-CORE-SOCKET-10, WEB-CORE-REQUEST-2

Jetty types appear in method signatures only in the package-private `RequestDispatchHandler`, `SocketDispatchHandler` and `RequestExtraction`, and in the `public` nested `SocketDispatchHandler.SocketConnectionListener` (its `onWebSocketOpen(Session)` is a public method with a Jetty type, required by the `MethodHandles.publicLookup()` constraint, WEB-CORE-SOCKET-10, and unreachable from application code). `KekropWeb` names Jetty types in no non-private signature; `KekropWebRequest`, `KekropWebResponse`, `KekropSocketConnection` and `KekropSocketAddress` hold no Jetty type at all, not even privately (WEB-CORE-REQUEST-2). Checkable by scanning the compiled classes.

### WEB-CORE-STRUCTURE-6 — No after() ordering is needed between a dispatcher-generating handler and the logger handler
- **kind:** info
- **depends:** LOGGER-HANDLER-DISCOVERY-1, ENGINE-RELOCATION-2, FRAMEWORK-OPACITY-1

`LoggableHandler#after()` returns the default empty set, so it declares no ordering dependency and nothing needs to declare one on it. After body relocation the wrapper carries the same name and descriptor the original had (ENGINE-RELOCATION-2), and a generated dispatcher never inspects a controller method's body (opaque, FRAMEWORK-OPACITY-1), needing only the declared name and descriptor from the verb-annotated signature, which `@Loggable`'s relocation never changes. The dispatcher's call resolves by ordinary virtual dispatch against whichever bytecode the single write-back produced, so the order of the two handlers is immaterial.

### WEB-CORE-STRUCTURE-7 — The kekrop-lifecycle dependency exists for the config loader and the module, as in kekrop-database-core
- **kind:** info
- **depends:** LIFECYCLE-CONFIG-1, LIFECYCLE-MODULE-1

`KekropWebConfigLoader` is built on the shared config source of `kekrop-lifecycle` (LIFECYCLE-CONFIG-1), and `KekropWebModule` is an ordinary `KekropModule` participant (LIFECYCLE-MODULE-1).

### WEB-CORE-STRUCTURE-8 — kekrop-web-core is the Jetty and Jackson runtime of the web feature, under the root package org.kekrop.web.core
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-7

Root package `org.kekrop.web.core`. `kekrop-web-core` is the Jetty 12 and Jackson runtime the generated dispatcher bytecode calls: the router and route table, value parsing, the JSON layer, RFC 7807 error bodies, interceptor support for sockets, CORS, the access log, configuration and startup (`KekropWebModule` and `KekropWeb.start(...)`). It ships into the application.

### WEB-CORE-STRUCTURE-9 — The Kekrop prefix is not a naming rule for the public types of this module
- **kind:** info
- **depends:** WEB-CORE-STRUCTURE-8

The `Kekrop` prefix marks the framework-facing entry types (`KekropWeb`, `KekropWebModule`, `KekropWebConfig`, `KekropWebConfigLoader`, `KekropWebRequest`, `KekropWebResponse`, the socket types) and most exception types (for example `KekropPayloadTooLargeException`). Helper and value types carry plain names: `ValueParsers`, `ProblemDetails`, `CorsPolicy`, `RouteTable`, `MultipartParser` and `TrustedProxyResolver`. The absence of the prefix on a type does not make it internal.
