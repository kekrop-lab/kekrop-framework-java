### DATABASE-IT-RUNNING-1 — Locally the rig is run with one command and starts its own PostgreSQL
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-8, INFRA-GITLAB-15

`mvn -pl kekrop-database-it -am -amd verify` is the whole recipe. With no `KEKROP_IT_*` variable set, `ItDatabaseSettings` falls through to the testkit's `TestcontainersDatabaseProvider`, which starts a container of the testkit's default image (DATABASE-TESTKIT-CONTAINERS-8, INFRA-GITLAB-15) and waits until it accepts connections before the first test needs it: no `docker compose up`, no healthcheck to wait on by hand, no teardown step. It requires a reachable Docker daemon. The suites run as before (`forkCount=1`, `reuseForks=true`, one physical database whose schema every test resets).

### DATABASE-IT-RUNNING-2 — To use an already-running database set the three variables and the explicit setting wins
- **kind:** info
- **depends:** DATABASE-IT-SETTINGS-2

Pointing the rig at a shared stand or a manually started container means setting `KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and `KEKROP_IT_DB_PASSWORD`; The explicit setting wins over the self-starting fallback, as it always has for CI.

### DATABASE-IT-RUNNING-3 — CI never self-starts a container and addresses a GitLab CI service container instead
- **kind:** info

The self-hosted runner's job containers get no docker socket directly, so `.gitlab-ci.yml` declares a `postgres` service and sets the three variables to reach it; no fixture or test code changes between local and CI.

### DATABASE-IT-RUNNING-4 — The suites run under failsafe, an unreachable database fails the build and the only sanctioned skip is -DskipITs
- **kind:** info

`maven-failsafe-plugin` 3.5.2 is bound to `integration-test` and `verify` (its default execution ids), so `mvn verify` runs the suites and fails the build on a red one; `integration-test` records failures without stopping the reactor so cleanup still runs, and `verify` then fails. No enabled-if or auto-skip detection is added on top: a silent skip is a false negative, not a green build. The explicit standard `-DskipITs` is the only sanctioned skip.

### DATABASE-IT-RUNNING-5 — The suites must not run in parallel because they share one database
- **kind:** info

The failsafe configuration is `forkCount=1` and `reuseForks=true` (the plugin default) with no `<parallel>` configuration: every `*IT` shares one physical database, so two tests racing the schema-reset window would stomp each other.

### DATABASE-IT-RUNNING-6 — Running the database-e2e profile locally is not served by this rig's self-starting fallback
- **kind:** info
- **depends:** DATABASE-E2E-CI-3, DATABASE-E2E-CI-2

The off-by-default `database-e2e` profile's sandboxes read the same `KEKROP_IT_*` names but through their own configuration classes, and `kekrop-database-e2e` has no Testcontainers fallback of its own. With a variable unset or blank, a sandbox's own class fails fast with its own message naming every missing variable and the `database-e2e` job, not with the selector's "neither mode is available" message, and there is no fallback address (DATABASE-E2E-CI-3). In practice the oracle is CI-only (DATABASE-E2E-CI-2).
