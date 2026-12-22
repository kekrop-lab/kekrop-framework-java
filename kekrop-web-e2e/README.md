# `kekrop-web-e2e`

**Internal test module.** End-to-end builds of sample applications that use the web feature, exercised over real
HTTP and WebSocket. Some sandboxes fail the build on purpose, to prove that a build-time check fires. Two need a
PostgreSQL (`idempotent-app` and `readme-app`, the root README's example). It is not published and not meant to be used.

It is built only with the Maven profile `web-e2e`: `mvn -Pweb-e2e -pl kekrop-web-e2e -am verify`.
The sample applications are under `src/it/`.
