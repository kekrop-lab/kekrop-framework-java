### WEB-E2E-FAILFAST-1 — Two route methods declaring one verb and path fail the real build with the duplicate-route message
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-4

The `duplicate-route` sandbox declares two `@Get("/dup")` methods on one controller. The build fails at `process-classes` and its `build.log` contains "duplicate route GET /dup". In a live run the rejection comes from the duplicate check of `OpenApiFragmentGenerator`.

### WEB-E2E-FAILFAST-2 — A @Query default that does not parse fails the real build
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-5

The `unparseable-default` sandbox declares `@Query(def = "abc")` on an `int` group method. The build fails and its `build.log` contains "does not parse into type".

### WEB-E2E-FAILFAST-3 — A non-static route handler method fails the real build
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-5

The `non-static-handler` sandbox declares a non-`static` `@Get` method (every route handler method is static). The build fails with `RouteTableBuilder.checkHandlerMethodIsStatic`'s "a route handler method must be static".

### WEB-E2E-FAILFAST-4 — A mutable static field on a controller fails the real build
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-6

The `mutable-static-field` sandbox declares a non-`final` static field on a controller (such a field is shared across every request thread). The build fails with `RouteTableBuilder.checkControllerFields`'s "declares a mutable (non-final) static field".

### WEB-E2E-FAILFAST-5 — Two methods for the same event and recipient on a socket class fail the real build
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-11

The `duplicate-socket-recipient` sandbox declares two `@OnOpen @ToSender` methods on one `@Socket` class (at most one method per event and recipient). The build fails with `SocketDispatcherGenerator.checkUniqueRecipient`'s "two methods declare the same (OnOpen, SENDER) pair".

### WEB-E2E-FAILFAST-7 — Two constants of one enum with one @Code fail the real build with the RouteTableException naming the enum, the constants and the code
- **kind:** req
- **depends:** WEB-HANDLER-ENUMCODE-2, WEB-E2E-FAILFAST-6

The `duplicate-enum-code` sandbox declares an enum `Trick` whose constants `SLEIGHT` and `CARD_TRICK` carry `@Code("trick")`, reached by a path parameter of one `@Get` controller; its only framework dependency besides the web artifacts is `kekrop-enum-code`. The build fails at `process-classes` and its `build.log` contains "enum org.kekrop.it.web.bad.Trick: constants SLEIGHT and CARD_TRICK have the same code 'trick'".

### WEB-E2E-FAILFAST-8 — A union that permits a class that is not a record fails the real build with the RouteTableException naming the union and the subtype
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-3, WEB-E2E-FAILFAST-6

The `non-record-variant` sandbox declares a `@Variants` union that permits a class that is not a record, reached by the `@Body` of one `@Post` controller. The build fails at `process-classes` and its `build.log` contains the message of `UnionSupport`: "@Variants type" followed by the union, "the permitted subtype" followed by the class, and "is not a record; a variant is a record, never a class or a sub-interface (WEB-HANDLER-VARIANTS-3)".

### WEB-E2E-FAILFAST-6 — A build-fails sandbox pins the cause of its failure, so a failure for the wrong reason never reads as green
- **kind:** info
- **depends:** WEB-E2E-FAILFAST-1

Each such sandbox is a minimal project bound to `process-classes` only (the point is the codegen step failing, never a runtime assertion), with `invoker.buildResult = failure` and a `verify.groovy` that asserts the exact rejection message in `build.log`. A bare `buildResult = failure` would pass on any failure. This is the discipline of `kekrop-maven-plugin/src/it/broken-descriptor`. The sandboxes are deliberately failing builds and must be enumerated before one is "fixed".
