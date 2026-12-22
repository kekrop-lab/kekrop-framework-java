### WEB-E2E-MULTIMODULE-1 — Route registrars of two separately compiled controller modules are both discovered on the combined classpath
- **kind:** req
- **depends:** MAVEN-PLUGIN-REGISTRAR-12, WEB-E2E-MECHANISM-2

`multi-module-app` is a nested reactor of `controller-a` and `controller-b`, two wholly independent modules (no shared package, no dependency between them), each declaring one `@Get` controller, woven by its own plugin execution into its own jar's `META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar`. `app` depends on both jars, declares no route and runs no plugin execution; its suite starts a real `KekropWeb` on the combined classpath and asserts that both `/alpha` and `/beta` are reachable.

### WEB-E2E-MULTIMODULE-2 — The sandbox is the standing proof that the registrars of independent modules are not shadowed
- **kind:** info
- **depends:** WEB-E2E-MULTIMODULE-1

`KekropWeb.prepare` aggregates every `ServiceLoader`-discovered registrar structurally (one provider per implementing class, with `ClassLoader.getResources` reading every jar's services file), so a second independent module's registrar is never silently missed; this sandbox shows that the shape holds for the web feature as it does for the database one.
