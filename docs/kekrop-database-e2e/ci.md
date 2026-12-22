### DATABASE-E2E-CI-1 — One PostgreSQL tag pin serves the verify job, the database-e2e job and the testkit default, and all move in one commit
- **kind:** info
- **depends:** DATABASE-IT-SETTINGS-4, DATABASE-TESTKIT-CONTAINERS-8, INFRA-GITLAB-15

The `.gitlab-ci.yml` job `database-e2e` carries a `postgres` service (database, user and password `kekrop_it`, alias `postgres`) with the image pin of INFRA-GITLAB-15, the same as the `verify` job's own service and `TestcontainersDatabaseProvider.DEFAULT_IMAGE` (DATABASE-TESTKIT-CONTAINERS-8). The places to change together when the pin is bumped are listed there. The major (18) also matches `PostgresDialect.supportedServerMajorVersion()` (DATABASE-IT-SETTINGS-4).

### DATABASE-E2E-CI-2 — The oracle's supported way to run is the database-e2e CI job and the module documents no local recipe
- **kind:** info

The module has no self-starting fallback, and its README carries no local-run recipe. The job's `script:` line is the single source of truth for how the oracle runs: `mvn $MAVEN_CLI_OPTS -Pdatabase-e2e -pl kekrop-database-e2e -am verify`. A developer who wants a local run reads that line and reproduces its inputs (a real PostgreSQL and the three `KEKROP_IT_*` variables) instead of following a second copy that can drift.

### DATABASE-E2E-CI-3 — A sandbox with an unset or blank connection variable fails fast naming every missing one, and there is no fallback address
- **kind:** info
- **depends:** DATABASE-E2E-CI-2

Each database-facing sandbox carries its own standalone connection config. It reads `KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and `KEKROP_IT_DB_PASSWORD`, and counts a null, empty or whitespace-only value as unset. With any of them unset, the sandbox fails fast with one message that names every missing variable and points at the `.gitlab-ci.yml` job `database-e2e`, the way the oracle runs. There is no fallback address, user or password. The configs do not use `TestDatabaseProviderSelector`, which would add a self-starting mode the CI-only oracle rules out.

### DATABASE-E2E-CI-4 — The job runs at master, the release checkpoint and on demand, skips a verified tree on the release merge request and tag, and is a manual merge barrier on other merge requests
- **kind:** info
- **depends:** INFRA-GITLAB-17, INFRA-GITLAB-21

Rules in order: a merge request from a `chore/release-vX.Y.Z` branch; a push to `master`; a push to a release branch; a release tag `vX.Y.Z`; a `web` or `api` pipeline; and any other merge-request pipeline as `when: manual` with `allow_failure: false` and no `changes:` filter, because `mr_merge` plays the job and cannot tell "never created" from "ran and passed". The narrowing is in the script: for a non-release merge request it fetches the diff base and exits 0 cheaply unless the diff touches `kekrop-database*`, `kekrop-maven-plugin/`, `kekrop-engine/`, the root `pom.xml` (except a change of only its `<revision>` line, INFRA-GITLAB-17) or `.gitlab-ci.yml`. On the release merge request and the release tag the vendored verified-tree skip, the first `script:` line, exits 0 when the `java-verified-tree-probe` verdict proves the same tree green, and the job runs in full otherwise (INFRA-GITLAB-21). The job image, `KEKROP_IT_*` variables and Maven-repo cache mirror the `verify` job.

### DATABASE-E2E-CI-5 — The job publishes the sandboxes' failsafe and surefire reports as JUnit artifacts
- **kind:** info
- **depends:** DATABASE-E2E-CI-4

Artifacts are kept for a week, `when: always`, with JUnit reports from `kekrop-database-e2e/target/it/*/target/failsafe-reports/TEST-*.xml` and `kekrop-database-e2e/target/it/**/target/surefire-reports/TEST-*.xml`. The second, recursive glob exists because `loader-app/app` also carries a plain JUnit 5 unit suite run under the default `test` phase, and a nested module's reports sit one directory deeper than an invoker project's own root.
