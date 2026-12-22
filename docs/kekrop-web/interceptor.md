### WEB-INTERCEPTOR-1 — Interceptor is a generic interface that declares no member
- **kind:** req

`Interceptor<T>` is a public interface with one type parameter and no method. `T` is the produced type that `kekrop-web-handler` reads off the implementing class's own generic signature.

### WEB-INTERCEPTOR-2 — @Intercepts names the serving interceptor and an optional ordering and is legal on an annotation type
- **kind:** req

`@Intercepts` targets only `TYPE` (which includes an annotation-type declaration, since the language does not narrow `TYPE` to exclude it), has `RetentionPolicy.CLASS`, declares `Class<? extends Interceptor<?>> value()` with no default (the serving implementation) and `Class<? extends Annotation>[] after() default {}` (marker annotations of interceptors that must run earlier).

### WEB-INTERCEPTOR-4 — before is not a literal interface method because its parameter list varies per implementation
- **kind:** info

Every implementation declares its own `before(...)`, bound exactly like a route handler method's parameters (interface groups, `@Body`, `@ClientIp`), and Java cannot express an abstract method whose parameter list varies per implementor. `kekrop-web-handler` discovers and validates each `before(...)` structurally and generates a direct call to it, never a fixed interface dispatch. Its declared return type is `T`. Refusing a request is a thrown exception whose status comes from `@StatusCode` on its class, the same mechanism a route handler's failure path uses; no separate refusal channel exists.

### WEB-INTERCEPTOR-5 — The marker sits on a parameter when the handler needs the result and on the method or class otherwise, and the interceptor runs once per request
- **kind:** info

The consumer declares their own marker annotation and their own `Interceptor<T>`. On a parameter (`@Secured User user`) the produced value lands in that parameter; on the method or class the interceptor runs but nobody needs a value (logging, rate limiting, a check whose only outcome is whether it threw). The interceptor runs at most once per request however many places the marker appears.

### WEB-INTERCEPTOR-6 — The binding is read in one hop from the marker's own declaration, which makes one marker one interceptor structural
- **kind:** info
- **depends:** ENGINE-NEIGHBOR-1, FRAMEWORK-OPACITY-1

The handler is dispatched from a controller and discovers a marker annotation there, so the one name in hand is the marker's qualified name. `Context.neighbor(exact qName)` fetches the marker's declaration and `@Intercepts` is read off it structurally. A declaration carries at most one instance of a non-repeatable annotation, so a marker's `@Intercepts` can name only one interceptor. The system does not declare the binding on the interceptor class, keeps no registry file mapping markers to interceptors, and never reads a method body to find a marker or an ordering (FRAMEWORK-OPACITY-1).

### WEB-INTERCEPTOR-10 — after names the markers of interceptors that run first and is relative ordering only
- **kind:** info
- **depends:** WEB-INTERCEPTOR-2, FRAMEWORK-ORDERING-7, LIFECYCLE-ORDERING-6

An entry naming no loaded interceptor's own marker is vacuously satisfied, never a hard failure; the default is no constraint. It mirrors `Handler#after()` (FRAMEWORK-ORDERING-7) and the module chain of `kekrop-lifecycle` (LIFECYCLE-ORDERING-6). The ordering algorithm is a `kekrop-web-handler` matter.

### WEB-INTERCEPTOR-11 — The system has no framework hook that runs after the handler
- **kind:** info

Interceptors run before the handler only. A first-line call can be forgotten and cannot be verified at build time (bodies are opaque) while a class-level annotation can; nothing analogous applies once the handler has already run, so post-handler work is the consumer's own code. This is distinct from `@Intercepts#after()`, which orders interceptors against each other before the handler runs.
