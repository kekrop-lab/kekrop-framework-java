### WEB-HANDLER-MAXBODYSIZE-1 — The @MaxBodySize cap of a route is resolved once at build time and is null when the route declares none
- **kind:** req
- **depends:** WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-INTERCEPTORS-6

`RouteTableBuilder.resolveMaxBodySizeBytes` reads `@MaxBodySize` off the route method through the model's annotation map, without classloading, and returns `null` for a route with no annotation, which keeps using the server's configured global default (`web.max-body-size-bytes`). It is called by `build` for validation and by `DispatcherGenerator` for generation, the same reuse as the throwable walk (WEB-HANDLER-FAILURECODES-5) and the interceptor resolution (WEB-HANDLER-INTERCEPTORS-6).

### WEB-HANDLER-MAXBODYSIZE-2 — A non-positive @MaxBodySize value fails the build
- **kind:** req
- **depends:** WEB-HANDLER-MAXBODYSIZE-1, WEB-BODY-11

A declared `@MaxBodySize.value()` that is not strictly positive fails the build, the message naming the method and the offending value.

### WEB-HANDLER-MAXBODYSIZE-3 — @MaxBodySize on a route whose body is multipart fails the build
- **kind:** req
- **depends:** WEB-HANDLER-MAXBODYSIZE-1, WEB-BODY-12

The multipart test is the `OpenApiFragmentGenerator.isMultipart` shape test also used for the 415 check. A multipart body is governed by its own, independently configured upload limits. A route with no `@Body` cannot be multipart, so `@MaxBodySize` is not required to sit beside a `@Body` parameter.

### WEB-HANDLER-MAXBODYSIZE-5 — The generated registration passes a per-route cap only for a route declaring @MaxBodySize
- **kind:** req
- **depends:** WEB-HANDLER-MAXBODYSIZE-1, WEB-BODY-10

A route without the annotation is registered exactly as before, byte-identical. Only a route that declares it is registered with its per-route cap, and the registered table reports that cap through `RouteMatch.Handled.maxBodySizeBytes()`.
