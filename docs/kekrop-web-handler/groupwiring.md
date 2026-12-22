### WEB-HANDLER-GROUPWIRING-1 — Four handlers, one per group-marker annotation, create each group implementation exactly once
- **kind:** req

`PathGroupImplementationHandler`, `QueryGroupImplementationHandler`, `HeaderGroupImplementationHandler` and `CookieGroupImplementationHandler` each own one of `@PathGroup`, `@QueryGroup`, `@HeaderGroup`, `@CookieGroup` and delegate to `GroupImplementationGenerator.generate(Context)`. The group annotations sit on the interface, and the engine dispatches a class to its handler once, so the implementation is created once per group interface however many controllers and verbs reference it. A second dispatch of the owning handler on the same interface collides, as it would in a live run.

### WEB-HANDLER-GROUPWIRING-5 — A group-marker annotation on a class instead of an interface is a build error naming the class
- **kind:** req
- **depends:** WEB-HANDLER-GROUPWIRING-1

`generate(Context)` throws `RouteTableException` naming the offending class, for example `@PathGroup class Foo {}`, instead of returning quietly. `@Target(ElementType.TYPE)` does not restrict placement to an interface and the compiler never enforces the documented interface-only placement; a silent skip would be the one place the module drops its rule that a missing or misused binding is a build error, and it would be invisible unless the class also appeared as a route parameter type.

### WEB-HANDLER-GROUPWIRING-6 — A shared group interface is generated exactly once through the real handlers
- **kind:** req
- **depends:** WEB-HANDLER-GROUPWIRING-1

A group interface shared by two verbs of one controller and by a second controller is backed by the same implementation class, and a further dispatch of the owning handler on it collides.
