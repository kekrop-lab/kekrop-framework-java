### WEB-HANDLER-CLASSPATH-1 — The codegen is build-time only and never lands on the application classpath
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-2, WEB-HANDLER-CLASSPATH-5

`kekrop-web-handler` is discovered by `kekrop-maven-plugin` through `ServiceLoader` in the plugin's handler layer (resolved through the descriptor of `kekrop-web`, WEB-HANDLER-CLASSPATH-5, or listed under the plugin's own dependencies), never from the user project's classpath: the same shape as `kekrop-database-handler` and `kekrop-logger-handler`. The generated dispatchers and registrars are what ship; this module does not.

### WEB-HANDLER-CLASSPATH-2 — The main sources of kekrop-web-handler never depend on kekrop-web-core
- **kind:** req

The production code depends on `kekrop-engine`, `kekrop-model` and `kekrop-web` (the route and parameter annotations it handles), and on no class in `org.kekrop.web.core`. An ArchUnit rule imports the main sources only and fails when any of them references that package.

### WEB-HANDLER-CLASSPATH-3 — Depending on the annotation surface keeps an HTTP server and a JSON library off the codegen classpath
- **kind:** info
- **depends:** WEB-HANDLER-CLASSPATH-2, FRAMEWORK-PAIRS-7

The api/core split of the web feature exists for exactly this reason (FRAMEWORK-PAIRS-7): a handler that compiled against `kekrop-web-core` would drag Jetty and Jackson onto the classpath of the build that runs the codegen. A regression would otherwise surface only as a runtime classpath surprise in a consuming application, never as a build failure, which is why the rule is machine-checked.

### WEB-HANDLER-CLASSPATH-4 — Runtime types of kekrop-web-core are referenced by qualified name only and are on the test classpath alone
- **kind:** info
- **depends:** WEB-HANDLER-CLASSPATH-2

The generators name every runtime type they emit a call to (`KekropWebHandler`, `KekropWebRouteRegistrar`, `ProblemDetails`, `ValueParsers`, `MultipartParser`, ...) by a string constant, never by a Java import. `kekrop-web-core` is a `test`-scope dependency so the tests can build the generated classes to real bytecode, load them and resolve the external calls through the classpath resolver; `kekrop-logger`, `kekrop-logger-handler` and `kekrop-bytecode` are test-scope for the same reason.

### WEB-HANDLER-CLASSPATH-5 — The kekrop-web jar ships a handler descriptor naming kekrop-web-handler, so one dependency suffices
- **kind:** req
- **depends:** WEB-HANDLER-CLASSPATH-1, FRAMEWORK-DISCOVERY-6, DATABASE-STRUCTURE-3, MAVEN-PLUGIN-DISCOVERY-21

The jar carries `META-INF/kekrop/handler.properties` with the single key `handler` set to `org.kekrop.framework:kekrop-web-handler:` plus the build's `${project.version}`, in the form of DATABASE-STRUCTURE-3. A project that depends on `kekrop-web` and declares `kekrop-maven-plugin` with no handler under the plugin's `<dependencies>` has the dispatchers and registrars of its controllers and socket classes generated; listing the handler there as well gives the same build (MAVEN-PLUGIN-DISCOVERY-21).

### WEB-HANDLER-CLASSPATH-6 — The consumer's controller or socket class is never modified: codegen emits separate classes beside it
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-4

A route method body is the consumer's own business logic and is opaque to the framework. For every controller the codegen creates a separate dispatcher class per route method and a registrar class, and for every socket class one dispatcher and one registrar; it never edits the controller or socket class. This follows the per-entity registrar shape of `kekrop-database-handler`.

### WEB-HANDLER-CLASSPATH-7 — The aggregated META-INF/services file is written by the plugin, never by this module
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-2, ENGINE-RESOURCE-1, MAVEN-PLUGIN-REGISTRAR-8, MAVEN-PLUGIN-REGISTRAR-10

The engine invokes a handler once per class and gives it no end-of-run signal, and `Context.registerResource` does not accumulate (ENGINE-RESOURCE-1). So `DispatcherGenerator` and `SocketDispatcherGenerator` neither write nor simulate the `KekropWebRouteRegistrar` and `KekropSocketRouteRegistrar` services files and register no aggregate resource; the plugin's post-run scanner builds them from the classes' own declared interfaces (MAVEN-PLUGIN-REGISTRAR-8, MAVEN-PLUGIN-REGISTRAR-10).
