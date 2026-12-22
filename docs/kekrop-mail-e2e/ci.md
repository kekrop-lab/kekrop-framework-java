### MAIL-E2E-CI-1 — The mail-e2e job carries a pinned PostgreSQL service and a pinned Mailpit service
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-4, MAIL-E2E-MECHANISM-5, INFRA-GITLAB-15, INFRA-GITLAB-19

The `.gitlab-ci.yml` job `mail-e2e` starts a `postgres` service with the image pin of INFRA-GITLAB-15 (database, user and password `kekrop_it`) and a Mailpit service with the pin of INFRA-GITLAB-19, and hands both to the sandbox through the environment of the job (MAIL-E2E-MECHANISM-5).

### MAIL-E2E-CI-2 — The supported way to run the oracle is the mail-e2e CI job and its script line is the single source
- **kind:** info
- **depends:** MAIL-E2E-MECHANISM-1, MAIL-E2E-MECHANISM-5, MAIL-E2E-CI-1

The job's `script:` line is `mvn $MAVEN_CLI_OPTS -Pmail-e2e -pl kekrop-mail-e2e -am verify`. A run that reproduces it needs a real PostgreSQL and a real Mailpit and the variables of MAIL-E2E-MECHANISM-5; the module's README carries no second copy of that recipe that could drift.

### MAIL-E2E-CI-3 — The job is a merge-barrier job that runs automatically at the same points as database-e2e, may skip a tree already verified, and decides from the diff on an ordinary merge request
- **kind:** info
- **depends:** MAIL-E2E-CI-2, INFRA-GITLAB-16, INFRA-GITLAB-17, INFRA-GITLAB-19, INFRA-GITLAB-21

The job is created and gated as INFRA-GITLAB-16 says and scoped by the mechanism of INFRA-GITLAB-17 with the scope of INFRA-GITLAB-19, and is declared as a barrier job in `.claude/mcp-gitlab-config.json`, whose declared barrier jobs are `web-e2e`, `database-e2e`, `mail-e2e` and `scheduler-e2e`. For a merge request from a release branch it runs the rig whatever the diff touches, unless the vendored verified-tree skip (the `java-verified-tree-probe` verdict, INFRA-GITLAB-21) proves the same tree green and the job exits 0 at once, as it may also on the release tag; for any other merge request it exits 0 without starting the reactor unless the diff touches `kekrop-mail*`, `kekrop-database*`, `kekrop-lifecycle`, `kekrop-metrics`, `kekrop-logger`, `kekrop-maven-plugin/`, `kekrop-engine/`, the root `pom.xml` (except a change of only its `<revision>` line, INFRA-GITLAB-17) or `.gitlab-ci.yml`, because a change to any of them can break the rig.

### MAIL-E2E-CI-4 — The job publishes the sandbox's failsafe and surefire reports as JUnit artifacts, and the failsafe report lists every scenario
- **kind:** info
- **depends:** MAIL-E2E-CI-2, MAIL-E2E-DELIVERY-1, MAIL-E2E-DELIVERY-2, MAIL-E2E-DELIVERY-3, MAIL-E2E-DELIVERY-4, MAIL-E2E-DELIVERY-5

Artifacts are kept for a week, `when: always`, with JUnit reports from `kekrop-mail-e2e/target/it/*/target/failsafe-reports/TEST-*.xml` and `kekrop-mail-e2e/target/it/**/target/surefire-reports/TEST-*.xml`. A green job shows one passing test per scenario of the delivery facts.
