#!/usr/bin/env bash
# Tests of the GitHub publication scripts (Task #1058) against a LOCAL fake of GitHub: a bare repository served over smart
# HTTP behind a token (git through `git http-backend`, the credential through askpass, exactly as against github.com) and the
# REST calls, both from `build-support/GithubApi.java fake-server`. No real token, no network beyond loopback, nothing is
# written outside a temporary directory. Each scenario builds a small private repository with every excluded path, runs the
# real build-support/github-publish.sh in it and inspects what reached the fake.
#
#   build-support/github-publish-test.sh            all scenarios
#   build-support/github-publish-test.sh <name>...  only the named scenarios (see the `scenario_` functions)
#
# Needs git, java, gitleaks (the pinned version) and curl. Exit 0 only when every check of every scenario holds.
set -euo pipefail
cd "$(dirname "$0")/.."
REAL="$PWD"

T="$(mktemp -d)"
# The helper is compiled once; every call of the source launcher would compile it again.
mkdir "$T/classes"
javac -nowarn -proc:none -d "$T/classes" build-support/GithubApi.java
FAKE_PID=""
BG_PID=""
stop_fake() {
  if [ -n "$FAKE_PID" ]; then
    kill "$FAKE_PID" 2>/dev/null || true
    wait "$FAKE_PID" 2>/dev/null || true
    FAKE_PID=""
  fi
}
cleanup() {
  [ -z "$BG_PID" ] || kill "$BG_PID" 2>/dev/null || true
  stop_fake
  rm -rf "$T"
}
trap cleanup EXIT

# The pipeline that runs these tests sets CI_* and GITLAB_CI (and may set GITHUB_* and KEKROP_* variables): the job under test
# must see only what a scenario gives it, so every such variable is removed from its environment.
UNSET=()
while IFS= read -r v; do
  UNSET+=(-u "$v")
done < <(compgen -e | grep -E '^(CI|CI_.*|GITLAB_.*|GITHUB_.*|KEKROP_.*)$' || true)
# The variables are removed from this shell too, so the fake server and the helper programs never inherit a token of the pipeline
# (a protected variable is in the environment of every job of a pipeline on a protected ref, this one included).
for ((i = 1; i < ${#UNSET[@]}; i += 2)); do
  unset "${UNSET[$i]}"
done
UNSET=()

REPO="kekrop-lab/kekrop-framework-java"
TOKEN="tok-test-$$-$RANDOM-not-a-real-secret"
# Values that the scan looks for are assembled from pieces: this file is part of the published tree and is scanned too.
EMAIL="12345+tester""@users.noreply.github.com"
PRIVATE_EMAIL="private.dev""@kek""rop.lo""cal"
bare="$T/gh/$REPO.git"
port=""

fails=0
total=0
check() { # <name> <command...>
  local name="$1"
  shift
  total=$((total + 1))
  if "$@"; then
    echo "  ok: $name"
  else
    echo "  FAIL: $name"
    fails=$((fails + 1))
    # The log of the last job run: what the job said (it never holds a secret: the scan and the credentials never print one).
    [ -n "${TEST_QUIET:-}" ] || [ ! -f "$T/out.log" ] || sed 's/^/      | /' "$T/out.log" | tail -n 12
  fi
}
check_no() { # <name> <command...>: holds when the command FAILS
  local name="$1"
  shift
  total=$((total + 1))
  if "$@"; then
    echo "  FAIL: $name"
    fails=$((fails + 1))
  else
    echo "  ok: $name"
  fi
}
eq() { [ "$1" = "$2" ]; }
log_has() { grep -qF -- "$1" "$T/out.log"; }
rgit() { git --git-dir="$bare" "$@"; }
r_refs() { rgit for-each-ref --format='%(refname) %(objectname)' | sort; }
r_count() { rgit rev-list --count "$1" 2>/dev/null || echo 0; }
hdr="$T/api.hdr"
printf 'Authorization: Bearer %s\n' "$TOKEN" > "$hdr"
api() { env -u GITLAB_CI java -cp "$T/classes" GithubApi "$1" --api-url "http://127.0.0.1:$port" --repo "$REPO" --header-file "$hdr" "${@:2}"; }
releases() { api release-list 2>/dev/null; }
n_releases() { releases | grep -c . || true; }
release_body() { # the body the fake holds for a tag: asked through the REST list of the fake via curl
  curl -fsS -H "Authorization: Bearer $TOKEN" "http://127.0.0.1:$port/repos/$REPO/releases?per_page=100" 2>/dev/null
}

start_fake() { # [fake-server options...]
  stop_fake
  rm -rf "$T/gh" "$T/port"
  mkdir -p "$T/gh/kekrop-lab" "$T/gitlab"
  git init --bare -q "$bare"
  git --git-dir="$bare" config http.receivepack true
  java -cp "$T/classes" GithubApi fake-server --root "$T/gh" --repo "$REPO" --token "$TOKEN" --port-file "$T/port" \
    --gitlab-dir "$T/gitlab" "$@" > "$T/fake.log" 2>&1 &
  FAKE_PID=$!
  local i
  for i in $(seq 1 150); do
    [ -s "$T/port" ] && break
    sleep 0.2
  done
  [ -s "$T/port" ] || { echo "the fake GitHub did not start:"; cat "$T/fake.log"; exit 1; }
  port="$(cat "$T/port")"
}

ident() { # run a git command with a private (non-public) identity
  GIT_AUTHOR_NAME="Private Dev" GIT_AUTHOR_EMAIL="$PRIVATE_EMAIL" GIT_COMMITTER_NAME="Private Dev" GIT_COMMITTER_EMAIL="$PRIVATE_EMAIL" "$@"
}

make_fixture() { # <dir>: a private repository with every excluded path, an untracked file, and the real scripts
  local d="$1"
  rm -rf "$d"
  mkdir -p "$d"
  (
    cd "$d"
    git init -q -b master .
    git config core.autocrlf false
    mkdir -p build-support src docs/infra .claude .idea ci/images .ci
    cp "$REAL/build-support/github-publish.sh" "$REAL/build-support/GithubApi.java" "$REAL/build-support/PublishScan.java" \
       "$REAL/build-support/gitleaks.toml" "$REAL/build-support/publish-excluded-paths.txt" "$REAL/build-support/github-askpass.sh" \
       build-support/
    printf '# A list with no entries (the fixture needs none).\n' > build-support/publish-accepted.txt
    printf '# Demo\n' > README.md
    printf 'class App { }\n' > src/App.java
    printf 'A guide.\n' > docs/guide.md
    printf 'private host http://%s/x and %s\n' "gitlab"":8929" "$PRIVATE_EMAIL" > docs/infra/private.md
    printf 'agent notes %s\n' "$PRIVATE_EMAIL" > .claude/agents.md
    printf '<x/>\n' > .idea/x.xml
    printf '{}\n' > .mcp.json
    printf 'claude\n' > CLAUDE.md
    printf 'x\n' > .worktreeinclude
    printf '0000000000000000000000000000000000000000\n' > .git-blame-ignore-revs
    printf 'job:\n' > .gitlab-ci.yml
    printf 'FROM scratch\n' > ci/images/Dockerfile
    printf '<settings/>\n' > .ci/settings.xml
    printf '//\n' > report-schema-normalize.cjs
    printf '//\n' > report-schema-normalize.test.cjs
    git add -A
    ident git commit -q -m "private history 1"
    printf 'untracked, must never be published\n' > untracked.txt
  )
}

new_version() { # <dir> <tag> [light]: one more private commit and the tag on it
  local d="$1" tag="$2"
  (
    cd "$d"
    printf '// %s\n' "$tag" >> src/App.java
    git add -A src
    ident git commit -q -m "private history $tag"
    if [ "${3:-}" = light ]; then
      git tag -f "$tag" > /dev/null
    else
      ident git tag -f -a "$tag" -m "Notes from the tag $tag" > /dev/null
    fi
  )
}

seed_master() { # a public repository that already has a master with one commit of its own (not the private history)
  local s="$T/seed"
  rm -rf "$s"
  mkdir -p "$s"
  (
    cd "$s"
    git init -q -b master .
    printf 'seed\n' > SEED.md
    git add -A
    GIT_AUTHOR_NAME="Seed" GIT_AUTHOR_EMAIL="seed@example.org" GIT_COMMITTER_NAME="Seed" GIT_COMMITTER_EMAIL="seed@example.org" git commit -q -m "seed"
  )
  git --git-dir="$bare" fetch -q "$s" "+refs/heads/master:refs/heads/${1:-master}"
}

job_rc=0
run_job() { # <fixture> <mode> [VAR=value ...]  -> $T/out.log, job_rc
  local fx="$1" mode="$2"
  shift 2
  rm -rf "$T/tmp"
  mkdir -p "$T/tmp"
  set +e
  (
    cd "$fx"
    env ${UNSET[@]+"${UNSET[@]}"} TMPDIR="$T/tmp" GITHUB_PUBLISH_TOKEN="$TOKEN" \
      KEKROP_GITHUB_REPO="$REPO" KEKROP_GITHUB_GIT_URL="http://127.0.0.1:$port/$REPO.git" KEKROP_GITHUB_API_URL="http://127.0.0.1:$port" \
      KEKROP_GITLAB_API_URL="http://127.0.0.1:$port/api/v4" CI_PROJECT_ID=7 CI_JOB_TOKEN=job-token-test \
      "$@" ${BASH_FLAGS:-bash} build-support/github-publish.sh "$mode"
  ) > "$T/out.log" 2>&1
  job_rc=$?
  set -e
}
publish() { # <fixture> <tag> [VAR=value ...]
  local fx="$1" tag="$2"
  shift 2
  local sha
  sha="$(git -C "$fx" rev-parse "$tag^{commit}")"
  run_job "$fx" publish CI_COMMIT_TAG="$tag" CI_COMMIT_SHA="$sha" "$@"
}
rehearse() { # <fixture> <pipeline id> [branch] [VAR=value ...]
  local fx="$1" id="$2" br="${3:-chore/release-v9.9.9}"
  shift 3 2>/dev/null || shift $#
  run_job "$fx" rehearsal CI_PIPELINE_ID="$id" CI_COMMIT_BRANCH="$br" CI_COMMIT_SHA="$(git -C "$fx" rev-parse HEAD)" "$@"
}

no_leak() { # the token appears in no log, no repository (private or public), no leftover temporary file
  ! grep -raqF -- "$TOKEN" "$T/out.log" "$1" "$T/gh" "$T/tmp" 2>/dev/null
}
nothing_left() { [ -z "$(ls -A "$T/tmp" 2>/dev/null)" ]; }
files_of() { rgit ls-tree -r --name-only "$1"; }

# ----------------------------------------------------------------------------------------------------------------------------
scenario_publish_and_rerun() {
  echo "== first release into an empty repository, then the same tag again, then a second release"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v1.0.0
  publish "$T/fx" v1.0.0
  check "the first publication succeeds" eq "$job_rc" 0
  check_no "the author address is not printed in the job log" log_has "users.noreply"
  check "master and the tag are on GitHub" eq "$(r_refs | awk '{print $1}' | tr '\n' ' ')" "refs/heads/master refs/tags/v1.0.0 "
  local head
  head="$(rgit rev-parse refs/heads/master 2>/dev/null || true)"
  check "the tag points at the commit of master" eq "$(rgit rev-parse refs/tags/v1.0.0)" "$head"
  check "exactly one commit, a root commit" eq "$(r_count refs/heads/master)" 1
  check "the message is Release v1.0.0" eq "$(rgit log -1 --format=%s master)" "Release v1.0.0"
  check "author and committer are the public identity" eq "$(rgit log -1 --format='%an <%ae> | %cn <%ce>' master)" "Andrei Lomakin <$EMAIL> | Andrei Lomakin <$EMAIL>"
  check "the tag is a plain pointer: it carries no identity" eq "$(rgit cat-file -t refs/tags/v1.0.0)" commit
  check_no "no private address in the commit" bash -c "git --git-dir='$bare' cat-file -p master | grep -q kekrop.lo''cal"
  check "the code is there" bash -c "git --git-dir='$bare' ls-tree -r --name-only master | grep -qx 'src/App.java'"
  local excluded
  excluded="$(files_of master | grep -E '^(\.claude|\.idea|ci/|\.ci/|docs/infra)|^(\.mcp\.json|CLAUDE\.md|\.worktreeinclude|\.git-blame-ignore-revs|\.gitlab-ci\.yml|report-schema-normalize)|untracked' || true)"
  check "no excluded path and no untracked file is published" eq "$excluded" ""
  check_no "no private commit object reached GitHub" bash -c "git --git-dir='$bare' cat-file -e $(git -C "$T/fx" rev-parse v1.0.0^{commit}) 2>/dev/null"
  check "one Release exists" eq "$(n_releases)" 1
  check "the Release carries the annotated tag message" bash -c "curl -fsS -H 'Authorization: Bearer $TOKEN' 'http://127.0.0.1:$port/repos/$REPO/releases/tags/v1.0.0' | grep -q 'Notes from the tag v1.0.0'"
  check "the token is nowhere" no_leak "$T/fx"
  check "no scratch file is left" nothing_left
  local before
  before="$(r_refs)"

  echo "-- the same tag again changes nothing"
  publish "$T/fx" v1.0.0
  check "the re-run succeeds" eq "$job_rc" 0
  check "no ref moved" eq "$(r_refs)" "$before"
  check "still one Release" eq "$(n_releases)" 1
  check "the log says there was nothing to do" log_has "no commit and no push"

  echo "-- a second release goes on top of the first"
  new_version "$T/fx" v1.1.0
  printf 'Second release notes from GitLab.\n\n- one change\n' > "$T/gitlab/v1.1.0.md"
  publish "$T/fx" v1.1.0
  check "the second publication succeeds" eq "$job_rc" 0
  check "two commits" eq "$(r_count refs/heads/master)" 2
  check "the parent is the first commit" eq "$(rgit rev-parse 'master^')" "$head"
  check "the notes are the GitLab Release description" bash -c "curl -fsS -H 'Authorization: Bearer $TOKEN' 'http://127.0.0.1:$port/repos/$REPO/releases/tags/v1.1.0' | grep -q 'Second release notes from GitLab'"

  echo "-- commit without tag and without Release: only the missing parts are created"
  rgit tag -d v1.1.0 > /dev/null
  api release-get v1.1.0 > /dev/null
  curl -fsS -X DELETE -H "Authorization: Bearer $TOKEN" "http://127.0.0.1:$port/repos/$REPO/releases/$(api release-get v1.1.0 | sed -n 's/^id=//p')" > /dev/null
  check "the Release is gone" eq "$(n_releases)" 1
  local tip
  tip="$(rgit rev-parse master)"
  publish "$T/fx" v1.1.0
  check "the re-run succeeds" eq "$job_rc" 0
  check "no second commit: master did not move" eq "$(rgit rev-parse master)" "$tip"
  check "still two commits" eq "$(r_count refs/heads/master)" 2
  check "the tag is back on the commit" eq "$(rgit rev-parse refs/tags/v1.1.0)" "$tip"
  check "the Release is back" eq "$(n_releases)" 2
  check "the log says it reused the commit" log_has "reusing it, no second commit"

  echo "-- tag without Release: only the Release is created"
  curl -fsS -X DELETE -H "Authorization: Bearer $TOKEN" "http://127.0.0.1:$port/repos/$REPO/releases/$(api release-get v1.0.0 | sed -n 's/^id=//p')" > /dev/null
  before="$(r_refs)"
  publish "$T/fx" v1.0.0
  check "the re-run succeeds" eq "$job_rc" 0
  check "no ref moved" eq "$(r_refs)" "$before"
  check "the Release is back" eq "$(n_releases)" 2

  echo "-- ANOTHER tree under an existing tag fails and overwrites nothing"
  (
    cd "$T/fx"
    printf '// changed after the release\n' >> src/App.java
    git add -A src
    ident git commit -q -m "after"
    ident git tag -f -a v1.0.0 -m "moved" > /dev/null
  )
  before="$(r_refs)"
  publish "$T/fx" v1.0.0
  check "the job fails" eq "$job_rc" 1
  check "the log says another tree" log_has "ANOTHER tree"
  check "no ref moved" eq "$(r_refs)" "$before"
  check "the token is nowhere" no_leak "$T/fx"
}

scenario_unreachable() {
  echo "== an unreachable API, an unreachable git host, a rejected credential: nothing is pushed or created"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v2.0.0
  publish "$T/fx" v2.0.0 KEKROP_GITHUB_API_URL=http://127.0.0.1:1
  check "an unreachable API fails the job" eq "$job_rc" 1
  check "the message names the question" log_has "cannot answer the question"
  check "nothing was pushed" eq "$(r_refs)" ""
  publish "$T/fx" v2.0.0 KEKROP_GITHUB_GIT_URL=http://127.0.0.1:1/x.git
  check "an unreachable git host fails the job" eq "$job_rc" 1
  check "the message names the question" log_has "which refs"
  check "nothing was pushed" eq "$(r_refs)" ""
  publish "$T/fx" v2.0.0 GITHUB_PUBLISH_TOKEN=wrong-token
  check "a rejected credential fails the job" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""
  check "nothing was created" eq "$(n_releases)" 0
  stop_fake
  start_fake --api-status 500
  publish "$T/fx" v2.0.0
  check "a failing API (HTTP 500) fails the job" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""
  stop_fake
  start_fake --fail-release-get 500
  publish "$T/fx" v2.0.0
  check "an unreadable answer to the Release question fails the job" eq "$job_rc" 1
  check "the message names the question" log_has "is there a Release for v2.0.0"
  check "nothing was pushed (the question is asked before any write)" eq "$(r_refs)" ""
  stop_fake
  start_fake --gitlab-status 500
  publish "$T/fx" v2.0.0
  check "an unreadable GitLab Release fails the job before any push" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""
  stop_fake
  start_fake --gitlab-hidden
  publish "$T/fx" v2.0.0
  check "a GitLab project that is not visible fails the job (a 404 on the Release is not 'none')" eq "$job_rc" 1
  check "the message says the Releases of the project cannot be listed" log_has "cannot be listed"
  check "nothing was pushed" eq "$(r_refs)" ""
  check "nothing was created" eq "$(n_releases)" 0
  stop_fake
  start_fake --no-push
  publish "$T/fx" v2.0.0
  check "a token without push permission fails the job" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""
}

scenario_refusals() {
  echo "== a missing variable is refused by name, before any request"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v2.0.0
  publish "$T/fx" v2.0.0 GITHUB_PUBLISH_TOKEN=
  check "no token: exit 1" eq "$job_rc" 1
  check "the message names GITHUB_PUBLISH_TOKEN" log_has "GITHUB_PUBLISH_TOKEN"
  run_job "$T/fx" publish CI_COMMIT_TAG=v2.0 CI_COMMIT_SHA=x
  check "a tag that is not vX.Y.Z is refused" eq "$job_rc" 1
  run_job "$T/fx" publish GITLAB_CI=true CI_COMMIT_TAG=v2.0.0 CI_COMMIT_SHA=x
  check "in CI an address other than the production ones is refused" eq "$job_rc" 1
  check "the message says so" log_has "in CI the repository must be"
  check "nothing was pushed" eq "$(r_refs)" ""

  echo "-- the author address comes from the API (who owns the token); an unusable answer fails before any write"
  local variant
  for variant in "--fail-user 500" "--user-id abc" "--user-login bad""@login" "--user-login -leading" "--user-id 12x45"; do
    stop_fake
    # shellcheck disable=SC2086
    start_fake $variant
    publish "$T/fx" v2.0.0
    check "'${variant%% *}' with a bad /user answer fails the job" eq "$job_rc" 1
    check "the message names the question" bash -c "grep -qE 'who owns the token|owner of the token' '$T/out.log'"
    check "nothing was pushed" eq "$(r_refs)" ""
    check "nothing was created" eq "$(n_releases)" 0
  done
  stop_fake
  start_fake --user-id 777 --user-login Some-Login1
  publish "$T/fx" v2.0.0
  check "another owner of the token publishes" eq "$job_rc" 0
  check "the commit carries the address built from the id and the login" \
    eq "$(rgit log -1 --format='%ae|%ce' master)" "777+Some-Login1""@users.noreply.github.com|777+Some-Login1""@users.noreply.github.com"
  check_no "the address is not printed" log_has "users.noreply"
}

scenario_default_branch() {
  echo "== the default branch of the repository is not master"
  start_fake --default-branch main
  make_fixture "$T/fx"
  new_version "$T/fx" v3.0.0
  publish "$T/fx" v3.0.0
  check "an empty repository: the job fails after the first push" eq "$job_rc" 1
  check "the message names the setting a person has to change" log_has "Settings, Branches"
  check "the token cannot change settings: the commit and the tag are there" eq "$(r_refs | wc -l | tr -d ' ')" 2
  check "no Release was created" eq "$(n_releases)" 0
  stop_fake
  start_fake --default-branch main
  seed_master main
  publish "$T/fx" v3.0.0
  check "a repository with another default branch: the job fails" eq "$job_rc" 1
  check "it fails BEFORE the push" log_has "Nothing was pushed"
  check "only the seed branch is there" eq "$(r_refs | awk '{print $1}' | tr '\n' ' ')" "refs/heads/main "
}

scenario_scan() {
  echo "== a planted secret, private host and address fail the job before any push, in the tree and in the notes"
  local secret mail host kind val i
  secret="gh""p_x7Kd92LmQ4vB1nZ8cT5rY3wH6jF0aS2eU9gP"
  mail="some""one""@gmail.com"
  host="http://gitlab"":8929/x"
  local kinds=(secret mail host)
  local rules=(github-pat email private-host)
  start_fake
  seed_master
  local seeded
  seeded="$(r_refs)"
  for i in 0 1 2; do
    kind="${kinds[$i]}"
    case "$kind" in secret) val="$secret" ;; mail) val="$mail" ;; host) val="$host" ;; esac
    make_fixture "$T/fx"
    (
      cd "$T/fx"
      printf 'value = %s\n' "$val" > src/Planted.txt
      git add -A src
      ident git commit -q -m planted
      ident git tag -a v4.0.0 -m "tag"
    )
    publish "$T/fx" v4.0.0
    check "a planted $kind in the tree fails the job" eq "$job_rc" 1
    check "the finding names file, line and rule" log_has "src/Planted.txt:1: ${rules[$i]}"
    check_no "the output does not show the value" log_has "$val"
    check "nothing was pushed" eq "$(r_refs)" "$seeded"
    check "nothing was created" eq "$(n_releases)" 0
    check "no scratch file is left" nothing_left
  done
  echo "-- the release notes"
  make_fixture "$T/fx"
  new_version "$T/fx" v4.0.0
  for i in 0 1 2 3 4; do
    case "$i" in
      0) val="$secret"; rule="github-pat" ;;
      1) val="$mail"; rule="email" ;;
      2) val="$host"; rule="private-host" ;;
      3) val="Fixed in #123"; rule="tracker-reference" ;;
      4) val="see https://x.example.org/p/-/merge_requests/3"; rule="private-gitlab-link" ;;
    esac
    printf '# Release 4.0.0\n\n- %s\n' "$val" > "$T/gitlab/v4.0.0.md"
    publish "$T/fx" v4.0.0
    check "planted '$rule' in the notes fails the job" eq "$job_rc" 1
    check "the finding names the notes line and the rule" log_has "release notes:3: $rule"
    check_no "the output does not show the text" log_has "$val"
    check "nothing was pushed" eq "$(r_refs)" "$seeded"
    check "nothing was created" eq "$(n_releases)" 0
  done
  rm -f "$T/gitlab/v4.0.0.md"
  echo "-- an excluded path that is missing from the tree"
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    git rm -q .mcp.json
    ident git commit -q -m "no mcp"
    ident git tag -a v4.1.0 -m "tag"
  )
  publish "$T/fx" v4.1.0
  check "the job fails" eq "$job_rc" 1
  check "the message names the path" log_has "'.mcp.json' is not in the tree"
  check "nothing was pushed" eq "$(r_refs)" "$seeded"
  echo "-- a tree that carries a gitleaks ignore file"
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    printf 'x\n' > .gitleaksignore
    git add -A
    ident git commit -q -m "ignore file"
    ident git tag -a v4.2.0 -m "tag"
  )
  publish "$T/fx" v4.2.0
  check "the job fails" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" "$seeded"
  echo "-- an accepted finding passes, a stale entry fails"
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    printf 'contact = %s\n' "$mail" > src/Contact.txt
    printf 'src/Contact.txt\temail\t%s\ta test fixture address\n' "$mail" >> build-support/publish-accepted.txt
    git add -A
    ident git commit -q -m "accepted"
    ident git tag -a v4.3.0 -m "tag"
  )
  publish "$T/fx" v4.3.0
  check "a finding accepted by a listed entry passes" eq "$job_rc" 0
  (
    cd "$T/fx"
    printf 'src/Gone.txt\temail\t%s\tused to be needed\n' "x""@nowhere.org" >> build-support/publish-accepted.txt
    git add -A
    ident git commit -q -m "stale"
    ident git tag -a v4.4.0 -m "tag"
  )
  publish "$T/fx" v4.4.0
  check "a stale entry fails the job" eq "$job_rc" 1
  check "the log names the entry" log_has "STALE accepted entry"
}

scenario_rehearsal() {
  echo "== the rehearsal on an empty repository, on a repository with a commit, after a failure, after a cancel"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v5.0.0
  rehearse "$T/fx" 101 chore/release-v5.0.0
  check "the rehearsal on an empty repository succeeds" eq "$job_rc" 0
  check "it says the Release part was not rehearsed" log_has "NOT rehearsed"
  check "it says there is no default branch" log_has "no default branch yet"
  check "it left no ref" eq "$(r_refs)" ""
  check "it created no Release" eq "$(n_releases)" 0
  check "no scratch file is left" nothing_left
  check "the real tree stayed local" log_has "is NOT sent"
  check "only the placeholder reached GitHub: a commit, a tree and one file" eq "$(rgit cat-file --batch-all-objects --batch-check | wc -l | tr -d ' ')" 3
  check_no "no file of the project reached GitHub" bash -c "git --git-dir='$bare' cat-file --batch-all-objects --batch-check | grep -c blob | grep -qvx 1"
  check "the text of the draft Release is scanned too" log_has "and the release notes"

  seed_master
  local seeded
  seeded="$(r_refs)"
  rehearse "$T/fx" 102 chore/release-v5.0.0
  check "the rehearsal on a repository with a commit succeeds" eq "$job_rc" 0
  check "it read the commit back" log_has "read back from GitHub"
  check "it reports the default branch" log_has "the default branch of"
  check "it created and deleted a draft Release" log_has "Deleted the draft Release"
  check "it deleted its ref" log_has "Deleted the rehearsal ref"
  check "the refs are as before" eq "$(r_refs)" "$seeded"
  check "no Release is left" eq "$(n_releases)" 0
  check "the log says the notes scan had nothing to scan" log_has "no release notes for v5.0.0"
  rehearse "$T/fx" 103 master
  check "on master it uses a throwaway version" log_has "0.0.0-rehearsal.103"
  check "it succeeds and cleans up" eq "$(r_refs)" "$seeded"
  rehearse "$T/fx" 104 feature/x
  check "on another branch it refuses" eq "$job_rc" 1

  echo "-- the notes of a GitLab Release for the version are scanned in the rehearsal too"
  printf 'Notes with #77 in them.\n' > "$T/gitlab/v5.0.0.md"
  rehearse "$T/fx" 105 chore/release-v5.0.0
  check "a tracker reference in the notes fails the rehearsal" eq "$job_rc" 1
  check "nothing was left behind" eq "$(r_refs)" "$seeded"
  printf 'Clean notes of the version.\n' > "$T/gitlab/v5.0.0.md"
  rehearse "$T/fx" 106 chore/release-v5.0.0
  check "clean notes pass" eq "$job_rc" 0
  rm -f "$T/gitlab/v5.0.0.md"

  echo "-- a failure after the push still deletes the ref and the draft"
  stop_fake
  start_fake --fail-create 500
  seed_master
  seeded="$(r_refs)"
  rehearse "$T/fx" 107 chore/release-v5.0.0
  check "the rehearsal fails" eq "$job_rc" 1
  check "it deleted its ref" eq "$(r_refs)" "$seeded"
  check "it left no Release" eq "$(n_releases)" 0

  echo "-- a cancel (SIGTERM) in the middle of the Release creation still cleans up"
  stop_fake
  start_fake --delay-create 6000
  seed_master
  seeded="$(r_refs)"
  (
    rm -rf "$T/tmp"
    mkdir -p "$T/tmp"
    cd "$T/fx"
    exec env ${UNSET[@]+"${UNSET[@]}"} TMPDIR="$T/tmp" GITHUB_PUBLISH_TOKEN="$TOKEN" KEKROP_GITHUB_REPO="$REPO" \
      KEKROP_GITHUB_GIT_URL="http://127.0.0.1:$port/$REPO.git" KEKROP_GITHUB_API_URL="http://127.0.0.1:$port" \
      KEKROP_GITLAB_API_URL="http://127.0.0.1:$port/api/v4" CI_PROJECT_ID=7 CI_JOB_TOKEN=job-token-test \
      CI_PIPELINE_ID=108 CI_COMMIT_BRANCH=chore/release-v5.0.0 CI_COMMIT_SHA="$(git rev-parse HEAD)" \
      bash build-support/github-publish.sh rehearsal
  ) > "$T/out.log" 2>&1 &
  BG_PID=$!
  local waited=0
  while [ "$(r_refs | grep -c rehearsal || true)" = 0 ] && [ "$waited" -lt 150 ]; do
    sleep 0.2
    waited=$((waited + 1))
  done
  check "the rehearsal ref was pushed before the cancel" eq "$(r_refs | grep -c 'refs/rehearsal/108' || true)" 1
  kill -TERM "$BG_PID" 2>/dev/null || true
  wait "$BG_PID" 2>/dev/null || true
  BG_PID=""
  check "after the cancel the ref is gone" eq "$(r_refs)" "$seeded"
  check "after the cancel no draft Release is left" eq "$(n_releases)" 0
  check "the log says it was interrupted" log_has "Interrupted"

  echo "-- the after_script (cleanup) deletes this pipeline's ref and draft, and only those"
  stop_fake
  start_fake
  seed_master
  local sha
  sha="$(rgit rev-parse master)"
  rgit update-ref refs/rehearsal/55 "$sha"
  rgit update-ref refs/rehearsal/56 "$sha"
  printf 'draft body\n' > "$T/body.md"
  api release-create v5.0.0-rehearsal.55 --name a --body-file "$T/body.md" --draft > /dev/null
  api release-create v5.0.0-rehearsal.56 --name b --body-file "$T/body.md" --draft > /dev/null
  run_job "$T/fx" cleanup CI_PIPELINE_ID=55 CI_COMMIT_BRANCH=chore/release-v5.0.0
  check "the cleanup succeeds" eq "$job_rc" 0
  check "it deleted the ref of its own pipeline" eq "$(r_refs | grep -c 'refs/rehearsal/55' || true)" 0
  check "it left the ref of another pipeline" eq "$(r_refs | grep -c 'refs/rehearsal/56' || true)" 1
  check "it left the draft of another pipeline and deleted its own" eq "$(releases | awk '{print $2}' | tr '\n' ' ')" "v5.0.0-rehearsal.56 "
  run_job "$T/fx" cleanup CI_PIPELINE_ID=55 CI_COMMIT_BRANCH=chore/release-v5.0.0 GITHUB_PUBLISH_TOKEN=
  check "a cleanup without the token has nothing to do and does not fail" eq "$job_rc" 0
}

scenario_notes_fallback() {
  echo "== the notes: a lightweight tag with no GitLab Release gets a one-line text; and the token is out of xtrace"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v6.0.0 light
  BASH_FLAGS="bash -x" publish "$T/fx" v6.0.0
  check "a publication under bash -x succeeds" eq "$job_rc" 0
  check "the Release body is the one-line text" bash -c "curl -fsS -H 'Authorization: Bearer $TOKEN' 'http://127.0.0.1:$port/repos/$REPO/releases/tags/v6.0.0' | grep -q 'Release v6.0.0.'"
  check "the token is in no xtrace output, no repository, no leftover" no_leak "$T/fx"
  check "the askpass script carries no token" bash -c "! grep -rqF '$TOKEN' '$T/tmp'"
}


scenario_tree_shape() {
  echo "== files no scanner reads, links, submodules, excluded names below the root or in another case"
  local secret host i f blob sha
  secret="gh""p_x7Kd92LmQ4vB1nZ8cT5rY3wH6jF0aS2eU9gP"
  host="gitlab"":8929"
  start_fake
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    # Files that are not plain text: no text scan reads them, so each is a finding that names the hash of its content.
    printf 'a\0b\n' > src/zero.dat
    for ((i = 0; i < ${#host}; i++)); do printf '%s\0' "${host:$i:1}"; done > src/utf16.txt
    printf 'PK\003\004\ntoken = %s\n' "$secret" > src/zip.txt
    printf '\037\213\010\ntoken = %s\n' "$secret" > src/gz.txt
    printf '\211PNG\r\n\032\ntoken = %s\n' "$secret" > src/img.png
    # Plain text that gitleaks skips by its path or by what its first bytes look like: the proof of reading reads it.
    printf '%%PDF-1.4\ntoken = %s\n' "$secret" > src/pdf.txt
    printf '\177ELF\ntoken = %s\n' "$secret" > src/elf.txt
    printf 'GIF89a\ntoken = %s\n' "$secret" > src/gif.txt
    mkdir -p x node_modules
    printf 'token = %s\n' "$secret" > x/gitleaks.toml
    printf 'token = %s\n' "$secret" > src/pic.svg
    printf 'token = %s\n' "$secret" > node_modules/y.txt
    printf 'token = %s\n' "$secret" > src/pkg-lock.json.lock
    git add -A
    ident git commit -q -m unscanned
    ident git tag -a v7.0.0 -m tag
  )
  publish "$T/fx" v7.0.0
  check "files no scanner reads fail the job" eq "$job_rc" 1
  for f in src/zero.dat src/utf16.txt src/zip.txt src/gz.txt src/img.png; do
    check "$f (not plain text) is an unscanned-file finding" log_has "$f:0: unscanned-file"
  done
  for f in src/pdf.txt src/elf.txt src/gif.txt; do
    check "the secret in $f (a start gitleaks skips) is found" log_has "$f:2: github-pat"
  done
  for f in x/gitleaks.toml src/pic.svg node_modules/y.txt; do
    check "the secret in $f (a path gitleaks skips) is found" log_has "$f:1: github-pat"
  done
  check_no "the secret in the unread files is not printed" log_has "$secret"
  check "nothing was pushed" eq "$(r_refs)" ""
  check "nothing was created" eq "$(n_releases)" 0

  echo "-- an accepted opaque file names the hash of its content; other content under the same path is a finding again"
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    printf 'a\0b\n' > src/blob.dat
    printf '# list\nsrc/blob.dat\tunscanned-file\t%s\ta test file\n' "$(sha256sum src/blob.dat | cut -d' ' -f1)" > build-support/publish-accepted.txt
    git add -A
    ident git commit -q -m accepted
    ident git tag -a v7.6.0 -m tag
  )
  publish "$T/fx" v7.6.0
  check "an opaque file accepted by the hash of its content passes" eq "$job_rc" 0
  (
    cd "$T/fx"
    printf 'a\0c\n' > src/blob.dat
    git add -A
    ident git commit -q -m changed
    ident git tag -a v7.7.0 -m tag
  )
  publish "$T/fx" v7.7.0
  check "other content under the same path fails the job" eq "$job_rc" 1
  check "the finding names the file" log_has "src/blob.dat:0: unscanned-file"
  # the first of the two runs above published a release into this fake: the next checks need an empty repository again
  stop_fake
  start_fake

  make_fixture "$T/fx"
  (
    cd "$T/fx"
    blob="$(printf 'target' | git hash-object -w --stdin)"
    git update-index --add --cacheinfo "120000,$blob,src/link"
    ident git commit -q -m link
    ident git tag -a v7.1.0 -m tag
  )
  publish "$T/fx" v7.1.0
  check "a symbolic link in the tree fails the job" eq "$job_rc" 1
  check "the message names the link" log_has "src/link"
  check "nothing was pushed" eq "$(r_refs)" ""

  make_fixture "$T/fx"
  (
    cd "$T/fx"
    sha="$(git rev-parse HEAD)"
    git update-index --add --cacheinfo "160000,$sha,sub/mod"
    ident git commit -q -m submodule
    ident git tag -a v7.2.0 -m tag
  )
  publish "$T/fx" v7.2.0
  check "a submodule in the tree fails the job" eq "$job_rc" 1
  check "the message names the path" log_has "sub/mod"
  check "nothing was pushed" eq "$(r_refs)" ""

  make_fixture "$T/fx"
  (
    cd "$T/fx"
    blob="$(printf 'x\n' | git hash-object -w --stdin)"
    for f in src/CLAUDE.md src/.idea/x.xml .Claude/a.md docs/Infra/x.md src/Ci/y.txt; do
      git update-index --add --cacheinfo "100644,$blob,$f"
    done
    ident git commit -q -m nested
    ident git tag -a v7.3.0 -m tag
  )
  publish "$T/fx" v7.3.0
  check "excluded names below the root or in another case fail the job" eq "$job_rc" 1
  for f in src/CLAUDE.md src/.idea/x.xml .Claude/a.md docs/Infra/x.md src/Ci/y.txt; do
    check "the message names $f" log_has "$f"
  done
  check "nothing was pushed" eq "$(r_refs)" ""
}

scenario_exact_bytes() {
  echo "== the bytes that are scanned are the bytes that are committed; no control character in a path; the notes get a canary"
  local secret f
  secret="gh""p_x7Kd92LmQ4vB1nZ8cT5rY3wH6jF0aS2eU9gP"
  start_fake
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    printf 'x.txt ident\n' > .gitattributes
    printf 'id: $Id$\n' > x.txt
    git add -A
    ident git commit -q -m ident
    ident git tag -a v8.0.0 -m tag
  )
  publish "$T/fx" v8.0.0
  check "a filter of .gitattributes that changes a file fails the job" eq "$job_rc" 1
  check "the message says the bytes differ" log_has "bytes that are scanned are not the bytes"
  check "nothing was pushed" eq "$(r_refs)" ""

  make_fixture "$T/fx"
  (
    cd "$T/fx"
    blob="$(printf 'x\n' | git hash-object -w --stdin)"
    git update-index --add --cacheinfo "100644,$blob,$(printf 'src/a\nb.txt')"
    ident git commit -q -m newline
    ident git tag -a v8.1.0 -m tag
  )
  publish "$T/fx" v8.1.0
  check "a path with a newline fails the job" eq "$job_rc" 1
  check "the message names the control character" log_has "control character"
  check "nothing was pushed" eq "$(r_refs)" ""
  make_fixture "$T/fx"
  (
    cd "$T/fx"
    blob="$(printf 'x\n' | git hash-object -w --stdin)"
    git update-index --add --cacheinfo "100644,$blob,$(printf 'src/a\tb.txt')"
    ident git commit -q -m tab
    ident git tag -a v8.2.0 -m tag
  )
  publish "$T/fx" v8.2.0
  check "a path with a tab fails the job" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""

  make_fixture "$T/fx"
  new_version "$T/fx" v8.3.0
  for f in '%PDF-1.4' '\0177ELF' 'PK\0003\0004'; do
    printf '%b\n\ntoken = %s\n' "$f" "$secret" > "$T/gitlab/v8.3.0.md"
    publish "$T/fx" v8.3.0
    check "a secret in notes that start like '$f' is found (the notes carry a canary)" eq "$job_rc" 1
    check "the finding names the notes line" log_has "release notes:3: github-pat"
    check_no "the secret is not printed" log_has "$secret"
    check "nothing was pushed" eq "$(r_refs)" ""
  done
  rm -f "$T/gitlab/v8.3.0.md"
}

scenario_scratch_cleanup() {
  echo "== the scratch directory with the credential files is removed when the script fails early"
  start_fake
  make_fixture "$T/fx"
  new_version "$T/fx" v7.4.0
  : > "$T/notadir"
  publish "$T/fx" v7.4.0 GIT_DIR="$T/notadir/x"
  check "a failing git init fails the job" eq "$job_rc" 1
  check "no scratch file is left" nothing_left
  check "nothing was pushed" eq "$(r_refs)" ""
  check "the token is nowhere" no_leak "$T/fx"
}

scenario_askpass() {
  echo "== the askpass program answers for the host of the repository only; a redirect is not followed"
  local a="$REAL/build-support/github-askpass.sh"
  ask() { KEKROP_GH_HOST="$1" KEKROP_GH_TOKEN=secret-ask bash "$a" "$2"; }
  check "the password for the host" eq "$(ask github.com "Password for 'https://github.com': ")" secret-ask
  check "the user name for the host" eq "$(ask github.com "Username for 'https://github.com': ")" x-access-token
  check "the password prompt names the user too" eq "$(ask github.com "Password for 'https://x-access-token""@github.com': ")" secret-ask
  check "another user at the host gets nothing" eq "$(ask github.com "Password for 'https://someone-else""@github.com': ")" ""
  check "a host that only starts with the name gets nothing" eq "$(ask github.com "Password for 'https://github.com.evil.example': ")" ""
  check "another host gets nothing" eq "$(ask github.com "Password for 'https://evil.example': ")" ""
  check "a host with a user part gets nothing" eq "$(ask github.com "Password for 'https://x""@evil.example': ")" ""
  check "a host with a port" eq "$(ask 127.0.0.1:8080 "Password for 'http://127.0.0.1:8080': ")" secret-ask
  check "another port gets nothing" eq "$(ask 127.0.0.1:8080 "Password for 'http://127.0.0.1:80801': ")" ""
  check "no host set: nothing is answered" eq "$(ask "" "Password for 'https://github.com': ")" ""
  start_fake --redirect-git localhost
  make_fixture "$T/fx"
  new_version "$T/fx" v7.5.0
  publish "$T/fx" v7.5.0
  check "a redirect of the git host fails the job" eq "$job_rc" 1
  check "nothing was pushed" eq "$(r_refs)" ""
  check "the token is nowhere" no_leak "$T/fx"
}

scenario_env_probe() {
  start_fake
  check "the test shell has no GITHUB_PUBLISH_TOKEN" eq "${GITHUB_PUBLISH_TOKEN:-}" ""
  check "the test shell has no CI_JOB_TOKEN" eq "${CI_JOB_TOKEN:-}" ""
  if [ -r "/proc/$FAKE_PID/environ" ]; then
    check_no "the fake server has no publishing variable in its environment" grep -aq leak-marker "/proc/$FAKE_PID/environ"
  else
    echo "  (no /proc here: the environment of the fake server is not read)"
  fi
}

scenario_env_clean() {
  echo "== the publishing variables are not in the environment of the test job or of the fake server"
  local rc=0
  GITHUB_PUBLISH_TOKEN=leak-marker-1 CI_JOB_TOKEN=leak-marker-2 bash "$REAL/build-support/github-publish-test.sh" env_probe > "$T/probe.log" 2>&1 || rc=$?
  sed 's/^/  | /' "$T/probe.log"
  check "the probe passes with the variables set outside" eq "$rc" 0
}

all=(publish_and_rerun unreachable refusals default_branch scan rehearsal notes_fallback tree_shape exact_bytes scratch_cleanup askpass env_clean)
if [ "$#" -gt 0 ]; then
  all=("$@")
fi
for s in "${all[@]}"; do
  "scenario_$s"
done

echo
if [ "$fails" -gt 0 ]; then
  echo "github-publish-test: $fails of $total checks FAILED"
  exit 1
fi
echo "github-publish-test: all $total checks passed"
