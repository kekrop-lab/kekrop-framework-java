### WEB-CORE-TESTING-1 — The pure logic is unit-tested directly and the Jetty adapter is proven by end-to-end tests over a real server
- **kind:** info
- **depends:** WEB-CORE-REQUEST-2

The route and socket tables, parsers, JSON, problem types, policies, the proxy resolver and the document merger are plain Java tested with plain values. `KekropWebRequest`, `KekropWebResponse` and `KekropSocketConnection` are constructed directly with capturing lambdas. The Jetty-facing behaviour (dispatch, CORS, limits, metrics, sockets, documents) is proven by end-to-end tests that start a real `KekropWeb` on an ephemeral port, discovering test registrars through test-scoped `META-INF/services` files. Structure checks read the module's own compiled classes through the JDK Class-File API, because the `CLASS`-retained annotations are invisible to reflection and "which types a class names" is a property of the class file.

### WEB-CORE-TESTING-6 — The routes of the standing end-to-end oracle live in the web-e2e module
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7, WEB-E2E-MECHANISM-1, WEB-E2E-MECHANISM-4

The end-to-end oracle that runs the real plugin and handler over sample code is `kekrop-web-e2e` (WEB-E2E-MECHANISM-1 to WEB-E2E-MECHANISM-4); this module's tests drive the runtime through hand-written registrars without the real handler.
