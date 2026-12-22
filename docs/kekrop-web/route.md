### WEB-ROUTE-1 — Each of the seven verb annotations is a method-level, CLASS-retained, repeatable build trigger with an optional path
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-4

`@Get`, `@Post`, `@Put`, `@Patch`, `@Delete`, `@Options` and `@Head` each target only `METHOD`, have `RetentionPolicy.CLASS`, carry `@KekropTrigger` (FRAMEWORK-MATCHING-4), declare `String value() default ""` (the route's own path), and are `@Repeatable` through their own nested `List` container (a `METHOD`-targeted, `CLASS`-retained annotation holding `value()` as an array of the verb annotation). The seven share one structural shape.

### WEB-ROUTE-2 — @Route is an optional class-level path prefix and is not itself a build trigger
- **kind:** req

`@Route` targets only `TYPE`, has `RetentionPolicy.CLASS`, declares `String value() default ""` (no prefix) and does not carry `@KekropTrigger`. A bare `@Route` with no verb-annotated method on the class is therefore invisible to the build, which is correct: it declares nothing to route.

### WEB-ROUTE-3 — The verb annotations carry the trigger because @Route is optional
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-5, FRAMEWORK-MATCHING-9

Only the reliably-present annotation carries `@KekropTrigger`, the same asymmetry as `@Table` (class) and `@Attribute` (field) in `kekrop-database`. The seven verb annotations are what the engine's annotation-scanner pre-filter and its forgotten-handler-dependency diagnostic key on (FRAMEWORK-MATCHING-5, FRAMEWORK-MATCHING-9); a controller is only meaningful once it declares at least one route method.

### WEB-ROUTE-4 — Several route annotations on one method are path aliases or verb aliases
- **kind:** info
- **depends:** WEB-ROUTE-1

`@Get("/a") @Get("/b")` serves one method under two paths (a path alias); stacking different verb annotations on one method serves it under both verbs (a verb alias). This is why the verb annotations are repeatable. Each route annotation's path is joined onto the controller's `@Route` prefix, if any.

### WEB-ROUTE-5 — Path joining and matching rules are fixed at build time, and the runtime route table applies the same rules
- **kind:** info
- **depends:** WEB-CORE-ROUTE-2, WEB-CORE-ROUTE-3, WEB-CORE-ROUTE-7

Joining is normalized (a trailing slash on either side is not significant), paths are case-sensitive, a template occupies a whole path segment such as `{id}` (no regular expressions and no wildcards), and a concrete segment beats a template one. A duplicate path and verb across the whole application is a build error. The check is made by `kekrop-web-handler` while it reads these annotations; the runtime `RouteTable` fails fast on the same duplicate as a last line of defence (WEB-CORE-ROUTE-7).

### WEB-ROUTE-6 — HEAD, OPTIONS and 405 are generated from the whole route table, never hand-written
- **kind:** info
- **depends:** WEB-CORE-ROUTE-6, WEB-CORE-ROUTE-5

`HEAD` is served automatically from a `GET` route (a consumer's own `@Head` on the same path cancels the automatic one). `OPTIONS` answers the `Allow` set, and an unmatched verb on a known path answers `405` with `Allow`; a consumer's own `@Options` handler cancels the automatic `OPTIONS` answer. The seven verbs are a closed set: no other HTTP method is routable.

### WEB-ROUTE-7 — The whole route table is printed into the build log so that no route is ever invisible
- **kind:** info
- **depends:** WEB-CODEGEN-1, WEB-HANDLER-FAILURECODES-1

Routing, parameter binding and every consistency check are resolved at build time (WEB-CODEGEN-1). The route table, with every path and verb, is printed into the build log by the build-time handler. The reachable-failure-code derivation is WEB-HANDLER-FAILURECODES-1.
