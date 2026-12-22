### MAIL-E2E-MECHANISM-1 — The module is built only when the root-pom mail-e2e profile is active
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7

The profile `mail-e2e` of the root `pom.xml` has the single effect of adding `<module>kekrop-mail-e2e</module>` to the reactor (`mvn -Pmail-e2e -pl kekrop-mail-e2e -am verify`) and declares no properties or plugins of its own. A plain `mvn verify`, and every ordinary merge-request build, never builds the module, because it needs a real PostgreSQL and a real SMTP catcher and its acceptance-sandbox build is meaningfully slower than the rest of the reactor's `verify`.

### MAIL-E2E-MECHANISM-2 — The module is never published and holds only the src/it sandbox
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-1

`maven.install.skip` and `maven.deploy.skip` are `true`, and `dependency-check.skip` is `true` (never published, so out of the scan scope). The module has no `src/main` and no `src/test/java` at its own root: its content is the standalone sandbox project under `src/it`.

### MAIL-E2E-MECHANISM-3 — The sandbox is wired exactly as a consumer would wire the mail feature and is built by a real Maven through the real plugin
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-1, MAIL-E2E-MECHANISM-4, MAIL-STRUCTURE-1, MAIL-STRUCTURE-2, DATABASE-E2E-SANDBOX-1, WEB-E2E-MECHANISM-2

The sandbox, `mail-app`, is a standalone Maven project driven by `maven-invoker-plugin` (the mechanism of DATABASE-E2E-SANDBOX-1 and WEB-E2E-MECHANISM-2): it depends on `kekrop-mail` and `kekrop-database-postgres` and is built with `kekrop-maven-plugin` (the `generate` and `config-example` goals), with no wiring a consumer could not write. `kekrop-mail` has no handler module of its own (MAIL-STRUCTURE-1); the database codegen that processes the outbox table runs through the plugin as for any consumer, and the sandbox declares no entity of its own. The sandbox runs in a forked, separate Maven process, never as a sibling of the framework reactor, and its failsafe `*IT` suites, in one reused fork, run the application against the real services of MAIL-E2E-MECHANISM-4.

### MAIL-E2E-MECHANISM-4 — The application runs against a real PostgreSQL and a real Mailpit SMTP catcher, never a fake connector or an in-process server
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-3

The outbox lives in a real PostgreSQL. The sender delivers over real SMTP to a real Mailpit, and every delivery assertion reads Mailpit's HTTP API or the outbox table: a delivery is never inferred from the absence of an error. The Mailpit image tag is pinned to one exact version.

### MAIL-E2E-MECHANISM-5 — A sandbox with an unset or blank service address fails fast naming every missing one, and there is no fallback address
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-4, DATABASE-E2E-CI-3, INFRA-GITLAB-19

The sandbox reads six variables from the environment of the process that invokes the outer module: `KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and `KEKROP_IT_DB_PASSWORD` for PostgreSQL (DATABASE-E2E-CI-3), and `KEKROP_IT_MAILPIT_HOST`, `KEKROP_IT_MAILPIT_SMTP_PORT` and `KEKROP_IT_MAILPIT_HTTP_PORT` for Mailpit. A null, empty or whitespace-only value counts as unset. With any of them unset it fails with one message naming every missing variable and pointing at the `.gitlab-ci.yml` job `mail-e2e`; a port that is not a number also fails. In CI the host is `mailpit`, the alias of the Mailpit service started from the project-registry image built from `axllent/mailpit:v1.31.6` (INFRA-GITLAB-19), and the ports are 1025 (SMTP) and 8025 (HTTP API).

### MAIL-E2E-MECHANISM-6 — The application is started by the lifecycle as a consumer starts it, with its settings handed over as settings objects and short sender timings
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-3, MAIL-E2E-MECHANISM-5, MAIL-MODULE-1, MAIL-CONFIG-6

A suite starts the application with one `KekropLifecycle.start` call, which finds the database and mail modules through `ServiceLoader`. The database and mail settings reach the lifecycle registry as settings objects, not through the environment or a `kekrop.properties` file. The environment carries only the six variables of MAIL-E2E-MECHANISM-5. The application uses the table-name prefix `e2e_`, the automatic schema-changes mode for its throwaway database, and the SMTP security `none`. The sender polls every second and retries a message after one to two seconds, so no scenario waits for the production defaults of MAIL-CONFIG-6.
