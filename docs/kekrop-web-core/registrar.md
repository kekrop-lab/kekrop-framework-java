### WEB-CORE-REGISTRAR-1 — Route and socket registrars are ServiceLoader SPIs whose providers all contribute to one shared builder
- **kind:** req

The route and socket registrars are discovered by `KekropWeb.prepare` through `ServiceLoader` over the context class loader, like `KekropEntityRegistrar`. Every discovered provider contributes to the same builder, which is built once, with no hidden static state. A route registrar may declare the header names its groups read (the empty set by default); `prepare` unions every registrar's declaration into one set handed to the one `CorsPolicy`.

### WEB-CORE-REGISTRAR-2 — The registrar's register method takes the shared builder as an argument instead of mutating a static registry
- **kind:** info

`KekropEntityRegistrar` has a parameterless `registerAll()` that mutates a static registry, a shape that fits `KekropDatabase`'s static, once-per-JVM `open()` and `get()` model. `KekropWeb.start()` returns a per-call instance, never a static singleton, and `RouteTable` is explicitly free of any global state, so `register` takes the shared builder as an explicit argument.

### WEB-CORE-REGISTRAR-3 — The allowed CORS headers are declared by the registrars because the runtime cannot read the header annotations
- **kind:** info
- **depends:** WEB-CORE-CORS-5

`@HeaderGroup` and `@Header` are `CLASS`-retained, so this module cannot read them at request time; only a build-time reader (`kekrop-web-handler`, generating the per-controller registrar) sees them. The generated override of `declaredHeaderNames()` is populated by the dispatcher generator from the same flattened parameter list the rest of that generator builds, never a second independent read of `@HeaderGroup`. A controller declaring no header parameter still contributes a real, empty (never `null`) set, the same "legitimate empty state, not a misconfiguration" shape as an empty route table. This is what makes the "added a header in code, forgot to update the CORS config" desync impossible by construction (WEB-CORE-CORS-5).

### WEB-CORE-REGISTRAR-4 — KekropWebHandler and KekropSocketHandler are the Jetty-free contracts a generated dispatcher implements
- **kind:** req

`KekropWebHandler` is a functional interface that handles one request and response. `KekropSocketHandler` handles connect (by default accepting with no interceptor values), open, message and close. Neither names a Jetty type. They are implemented directly by `kekrop-web-handler`'s generated dispatchers.

### WEB-CORE-REGISTRAR-5 — The services files for the registrars are written by kekrop-maven-plugin
- **kind:** info
- **depends:** WEB-CORE-REGISTRAR-1, MAVEN-PLUGIN-REGISTRAR-10

The generalized scanner lists every class implementing a scanned SPI, including both registrars here (MAVEN-PLUGIN-REGISTRAR-10).
