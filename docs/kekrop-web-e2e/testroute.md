### WEB-E2E-TESTROUTE-1 — A controller declared only under src/test/java is woven by the generate-test goal and served
- **kind:** req
- **depends:** MAVEN-PLUGIN-GENERATETEST-1, MAVEN-PLUGIN-GENERATETEST-2, WEB-HANDLER-CLASSPATH-5

The `test-route` sandbox has no `src/main`: a `@Route` controller, a refusal exception (`403`, `TEST_ROUTE_REFUSED`) and an `@Intercepts` interceptor (the produced-value and refusal shape that `SecuredInterceptor` proves for a production route) all sit under `src/test/java`. The project enables only the `generate-test` execution of `kekrop-maven-plugin`, never `generate`, and needs no `kekrop-web-handler` under the plugin's dependencies (WEB-HANDLER-CLASSPATH-5). `KekropWeb.start(...)` discovers the woven dispatcher through `ServiceLoader` reading `target/test-classes/META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar`; the test never names the generated class.

### WEB-E2E-TESTROUTE-2 — A valid Authorization header returns the identity that the interceptor produced
- **kind:** req
- **depends:** WEB-E2E-TESTROUTE-1

Over real HTTP the response body carries back exactly the identity `before(...)` produced, proving the interceptor ran against a route woven only into `target/test-classes`.

### WEB-E2E-TESTROUTE-3 — A request without Authorization is refused with the declared 403 and TEST_ROUTE_REFUSED
- **kind:** req
- **depends:** WEB-E2E-TESTROUTE-1

The exact status and machine-readable code are those the exception's own `@StatusCode` and `@ErrorCode` declare.

### WEB-E2E-TESTROUTE-4 — The built main jar carries no class and no services entry, and surefire demonstrably ran both tests
- **kind:** req
- **depends:** WEB-E2E-TESTROUTE-1, MAVEN-PLUGIN-GENERATETEST-2

`verify.groovy` reads `build.log` for "BUILD SUCCESS" and for surefire's summary of two tests run with no failure, errors or skips (a build where surefire found nothing to run would also report success), and reads the built jar directly: it holds no `.class` file and no `META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar` entry, because `generate-test` writes only into `target/test-classes` (MAVEN-PLUGIN-GENERATETEST-2). The archiver's `META-INF/maven/**` bookkeeping is expected and not asserted against.

### WEB-E2E-TESTROUTE-5 — The sandbox's endpoint test runs under surefire because no production route exists to gate behind integration-test
- **kind:** info

Every other sandbox's `*IT` suites run under `maven-failsafe-plugin` because they exercise a production route woven at `process-classes`, an earlier phase. `generate-test` is bound to `process-test-classes`, between `test-compile` and `test`, so an ordinary surefire test bound to `test` sees the woven `target/test-classes` and needs no later phase. The naming trap of the weaving fixture of `kekrop-maven-plugin/src/it/generate-test` (a plain POJO deliberately not named to match surefire's test patterns) does not apply: the sandbox's endpoint test is the test surefire must run. The sandbox's results reach CI through the surefire glob of the job.
