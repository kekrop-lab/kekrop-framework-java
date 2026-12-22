### WEB-HANDLER-ANCESTRY-1 — A superclass walk treats a null superclass type as the JDK boundary and stops without error
- **kind:** req

`KekropPlainClass.getSuperClassType()` is `null` for `java.lang.Object` and for every plain class whose own superclass is `Object`, such as `java.lang.Throwable`. `RouteTableBuilder.resolveStatusCode`, `resolveErrorCode`, `isSubtypeOf` and `DispatcherGenerator.collectAncestorsInSet` (reused by `OpenApiFragmentGenerator` and `SocketDispatcherGenerator`) read the type once and stop cleanly on `null`. A route with two or more declared throwables, or an exception with no `@ErrorCode` or `@StatusCode` anywhere in its chain, therefore builds.
