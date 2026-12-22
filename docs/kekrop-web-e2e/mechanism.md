### WEB-E2E-MECHANISM-1 — The module is built only when the root-pom web-e2e profile is active
- **kind:** info

The profile `web-e2e` of the root `pom.xml` has the single effect of adding `<module>kekrop-web-e2e</module>` to the reactor (`mvn -Pweb-e2e -pl kekrop-web-e2e -am verify`). A plain `mvn verify`, and every ordinary merge-request pipeline, never builds the module, because the acceptance-sandbox build is meaningfully slower than the rest of the reactor's `verify`.

### WEB-E2E-MECHANISM-2 — Every top-level directory under src/it is a standalone Maven project wired as an end user would wire the feature
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-1, FRAMEWORK-DISCOVERY-4

A `maven-invoker-plugin` sandbox (the mechanism of `kekrop-database-e2e`; invoker 3.9.0) builds each directory against an isolated repository `target/it-repo` that the `install` goal seeds. `kekrop-web` (the light api) and `kekrop-web-core` (the runtime) are on the sandbox's compile classpath; the heavy `kekrop-web-handler` is on neither classpath: the plugin resolves it through the descriptor of `kekrop-web` into its own handler layer, so `ServiceLoader` finds it at build time and it never reaches the sandbox's runtime classpath (FRAMEWORK-DISCOVERY-4). `multi-module-app` is a small nested reactor. `<goals>` is deliberately unset: each sandbox's `invoker.properties` carries its own `invoker.goals`.

### WEB-E2E-MECHANISM-3 — The sandboxes build and weave with the kekrop-web dependency alone, and one sandbox keeps the former manual wiring
- **kind:** req
- **depends:** WEB-E2E-MECHANISM-2, WEB-HANDLER-CLASSPATH-5, MAVEN-PLUGIN-DISCOVERY-21

The sandboxes, apart from the `manual` module named next, declare `kekrop-maven-plugin` with no `kekrop-web-handler` under its `<dependencies>`: they build, and their controllers and socket classes are woven and served, through the descriptor of `kekrop-web` (WEB-HANDLER-CLASSPATH-5). The sandbox `manual-wiring` is one nested reactor of two modules built from the same sources: `single` with the descriptor alone and `manual` with `kekrop-web-handler` also listed under the plugin's `<dependencies>`, the former wiring. Both build, and the generated classes, rewritten classes and services files of the two are identical, byte for byte (MAVEN-PLUGIN-DISCOVERY-21). The sandboxes are the end-to-end proof of both wirings.

### WEB-E2E-MECHANISM-4 — The reactor edges are test-scope and the artifacts are also listed in extraArtifacts
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-2

`kekrop-web-e2e/pom.xml` declares `test`-scope dependencies on `kekrop-maven-plugin`, `kekrop-web`, `kekrop-web-core`, `kekrop-web-handler`, `kekrop-enum-code`, `kekrop-paging`, `kekrop-monitor` and `kekrop-logger-handler` (reached through the descriptor of `kekrop-logger`), and for the `idempotent-app` sandbox on `kekrop-web-idempotency`, `kekrop-scheduler-handler` (reached through the descriptor of `kekrop-scheduler`), `kekrop-database`, `kekrop-database-handler`, `kekrop-database-postgres` and `kekrop-database-testkit`, only so that `-am` builds and orders them (the module has no compile dependency of its own). The invoker `install` goal's dependency walk does not follow test-scope edges, so the same fourteen are listed in `extraArtifacts`, resolved with their transitive dependencies in runtime scope, as in `kekrop-database-e2e`.

### WEB-E2E-MECHANISM-5 — The supported way to run the rig is the web-e2e job of .gitlab-ci.yml
- **kind:** info
- **depends:** WEB-E2E-IDEMPOTENT-1

The job (stage `verify`) runs `mvn -Pweb-e2e -pl kekrop-web-e2e -am verify` and publishes the failsafe and surefire reports of every sandbox as JUnit artifacts. No documented local-run recipe exists. Only the `idempotent-app` sandbox needs a database; how the job provides it is the infrastructure record's concern, and the sandbox's own rule is WEB-E2E-IDEMPOTENT-1.

### WEB-E2E-MECHANISM-6 — The job fires automatically at the release checkpoint, and exits early on the release merge request and the release tag when the verified-tree skip proves the tree green
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-5, INFRA-GITLAB-21

The rules match a push to the release branch (`chore/release-vX.Y.Z`), a merge request from that branch to `master` and the release tag, the same three cases the vendored `java-qodana` job uses, and a pipeline started from the web or the API. On the release merge request and the release tag the first line of the job's `script:` is the vendored verified-tree skip wrapper: it exits 0 at once when the `java-verified-tree-probe` verdict proves the same tree green and runs in full otherwise (INFRA-GITLAB-21).

### WEB-E2E-MECHANISM-7 — On an ordinary merge request the job is always created, as a manual job that may not fail, and is played once at merge time
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-5

It is created with no `changes:` filter, `when: manual` and `allow_failure: false`, idle on every ordinary push and played deliberately by `mr_merge`, which gates the merge on it; the declared barrier list is `barrier.jobs` in `.claude/mcp-gitlab-config.json` (`web-e2e` and `database-e2e`). The job is created unconditionally because `mr_merge` cannot tell "never created by a `changes:` filter" from "created, ran, passed", so a `changes:`-dropped job would read as a broken barrier and never as a skip.

### WEB-E2E-MECHANISM-8 — The scoping that a changes filter would express lives in the job script, and a release-branch merge request runs the rig unless the tree is already verified
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-6, WEB-E2E-MECHANISM-7, INFRA-GITLAB-17

Against the merge request's own diff base the script runs the reactor only when the diff touches `kekrop-web*` (its path prefix, `-e2e` itself included), `kekrop-maven-plugin/`, `kekrop-engine/`, the root `pom.xml` (except a change of only its `<revision>` line, INFRA-GITLAB-17) or `.gitlab-ci.yml`, and otherwise exits 0 cheaply without starting the reactor. A merge request from a release branch is matched by the earlier release rule and runs the rig whatever it touches, unless the verified-tree skip, which runs before this scoping, has already exited the job on a green verdict for the same tree (WEB-E2E-MECHANISM-6).

### WEB-E2E-MECHANISM-9 — The invoker is configured to run a verify.groovy post-build hook where a sandbox ships one
- **kind:** info

`postBuildHookScript` is `verify` and the Groovy interpreter is a plugin dependency (version pinned like `kekrop-maven-plugin/pom.xml`'s). A sandbox without a `verify.groovy` is unaffected: the invoker skips a named hook script that does not exist for a project and never fails on its absence. The sandboxes that ship one are the five build-fails fixtures and `test-route`; `sample-app`, `multi-module-app` and `idempotent-app` ship none.
