### SCHEDULER-E2E-CI-1 — The supported way to run the oracle is the scheduler-e2e CI job and its script line is the single source
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-1, SCHEDULER-E2E-MECHANISM-4

The `.gitlab-ci.yml` job `scheduler-e2e` (stage `verify`) has the `script:` line `mvn $MAVEN_CLI_OPTS -Pscheduler-e2e -pl kekrop-scheduler-e2e -am verify`. The job declares no `services:` block and reads no environment bridge, because the rig needs no service (SCHEDULER-E2E-MECHANISM-4); the module's README carries no second copy of the recipe that could drift.

### SCHEDULER-E2E-CI-2 — The job runs automatically at the release checkpoint and on a push to master, and on any other merge request it is a manual merge-barrier job
- **kind:** info
- **depends:** SCHEDULER-E2E-CI-1, INFRA-GITLAB-16, INFRA-GITLAB-21

The job is created and gated as INFRA-GITLAB-16 says for `mail-e2e`, with no `changes:` filter: it runs automatically on a push to `master`, on a push to a release branch `chore/release-vX.Y.Z`, on the merge request from that branch, on the release tag `vX.Y.Z` and on a manual or API-triggered pipeline. The tag case makes `publish` wait for it, by stage order. On the release merge request and the tag the job may exit early through the vendored verified-tree skip (INFRA-GITLAB-21). On any other merge-request pipeline it is created with `when: manual` and `allow_failure: false`, and it is declared a barrier job in `barrier.jobs` of `.claude/mcp-gitlab-config.json` beside `database-e2e`, `web-e2e` and `mail-e2e`, so the merge tool plays it once at merge time and gates the merge on it.

### SCHEDULER-E2E-CI-3 — On an ordinary merge request the job decides from the diff whether to start the reactor, and a release-branch merge request runs it unless the tree is already verified
- **kind:** info
- **depends:** SCHEDULER-E2E-CI-2, INFRA-GITLAB-17, INFRA-GITLAB-21

On a release merge request or the release tag pipeline the job's first `script:` line, the vendored verified-tree skip, exits 0 when the `java-verified-tree-probe` verdict proves the same tree green (INFRA-GITLAB-21). Otherwise a release-branch merge request runs the rig whatever the diff touches. For any other merge request it exits 0 without starting the reactor unless the diff touches `kekrop-scheduler*` (the module, its handler and the rig itself), `kekrop-api/`, `kekrop-lifecycle`, `kekrop-metrics`, `kekrop-logger`, `kekrop-paging/`, `kekrop-database*`, `kekrop-sample*`, `kekrop-broken-sample/`, `kekrop-maven-plugin/`, `kekrop-engine/`, `kekrop-bytecode/`, `kekrop-model/`, `build-support/`, the root `pom.xml` (except a change of only its `<revision>` line, INFRA-GITLAB-17) or `.gitlab-ci.yml`. The list is the reactor closure of `-pl kekrop-scheduler-e2e -am` plus `build-support/`, whose gate scripts run in every build, because a change to any of them can break the rig.

### SCHEDULER-E2E-CI-4 — The job publishes the sandbox's failsafe and surefire reports as JUnit artifacts
- **kind:** info
- **depends:** SCHEDULER-E2E-CI-1, SCHEDULER-E2E-DISCOVERY-1, SCHEDULER-E2E-LIFECYCLE-1, SCHEDULER-E2E-LIFECYCLE-2, SCHEDULER-E2E-FAILURE-1, SCHEDULER-E2E-FAILURE-2

Artifacts are kept for a week, `when: always`, with JUnit reports from `kekrop-scheduler-e2e/target/it/*/target/failsafe-reports/TEST-*.xml` and `kekrop-scheduler-e2e/target/it/**/target/surefire-reports/TEST-*.xml`. A green job shows one passing test per scenario of the facts above.
