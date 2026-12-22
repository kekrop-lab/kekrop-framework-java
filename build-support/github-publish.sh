#!/usr/bin/env bash
# The body of the CI jobs github-publish and github-rehearsal (Task #1058, facts INFRA-PUBLICATION-26 to -41): publishes ONE
# clean commit per release, the tree of the release tag without the private paths, with the same tag and a GitHub Release,
# to the default branch of the public repository. The private history is never pushed.
#
#   build-support/github-publish.sh publish     tag pipeline vX.Y.Z (after central-publish succeeded): commit + tag + Release
#   build-support/github-publish.sh rehearsal   the same steps with no second code path, into the ref refs/rehearsal/<pipeline id>
#                                               and a DRAFT Release; reads its commit back, deletes both at the end of the job,
#                                               also after a failure or a cancel
#   build-support/github-publish.sh cleanup     the `after_script` of the rehearsal job (it also runs after a cancel): deletes the
#                                               ref and the draft Release named with THIS pipeline id, nothing else
#
# The steps of publish, in this order, with nothing written to GitHub before step 7:
#   1. refuse by variable name when GITHUB_PUBLISH_TOKEN is missing (no request is made);
#   2. build the published tree from the TAGGED COMMIT with git plumbing and a temporary index (never from the working
#      directory, so nothing untracked gets in): the tag's tree minus the paths of build-support/publish-excluded-paths.txt;
#      an excluded path that is not in the tree fails the job, and so does a path with a control character; the files the scan
#      reads must be byte for byte the blobs of that tree (no filter of .gitattributes may change one);
#   3. read the release notes: this project's GitLab Release of the tag, else the annotated tag message;
#   4. scan the exact tree and the notes (gitleaks at its pinned version, then the project's own rules and the accepted
#      list, build-support/PublishScan.java); a finding fails the job; no finding prints its text;
#   5. ask GitHub, read-only, three-outcome (there / not there / unknown; unknown fails): the repository, the refs, the Release;
#   6. decide: tag there -> its commit must carry exactly this tree (another tree under an existing tag fails, it is never
#      overwritten) and nothing is pushed; tag missing and the tip of master is `Release vX.Y.Z` with this tree -> reuse it;
#      else one new commit on top of the tip (a root commit on an empty repository);
#   7. push the commit and the tag in one atomic push, never forced; read the default branch (it must be master); create
#      the Release when it is missing; read it back.
# Every re-run therefore creates only what is missing and changes nothing in a complete publication.
#
# The git work happens in a private scratch repository (alternates to the checkout's objects, no refs of the private
# history), so no private commit, branch or tag can reach GitHub: only the objects of the one new commit are sent.
#
# Credentials. GITHUB_PUBLISH_TOKEN (protected, masked) is taken out of the environment at the start. git gets it through an
# askpass script that reads it from the environment of that one git command; the GitHub API gets it through a header file in
# a private temporary directory outside the checkout, removed at the end. It is never an argument, never in a URL, never in
# .git/config, never in an artifact, and xtrace is switched off for the whole script. The GitLab Release is read with the job
# token (JOB-TOKEN header, header file too) from KEKROP_GITLAB_API_URL (the job container reaches the coordinator by its network
# alias, set in .gitlab-ci.yml, not by CI_API_V4_URL, which names the external address).
#
# Variables (CI): CI_COMMIT_TAG (publish) | CI_COMMIT_BRANCH and CI_PIPELINE_ID (rehearsal), CI_COMMIT_SHA, CI_PROJECT_ID,
# CI_JOB_TOKEN, KEKROP_GITLAB_API_URL, GITHUB_PUBLISH_TOKEN. The author address is not a variable: the job asks the API who
# owns the token (GET /user) and builds <id>+<login>@users.noreply.github.com; it is never printed. In CI only the production GitHub addresses are accepted (GITLAB_CI set);
# outside CI KEKROP_GITHUB_REPO / KEKROP_GITHUB_GIT_URL / KEKROP_GITHUB_API_URL point at a fake (build-support/GithubApi.java
# fake-server, used by build-support/github-publish-test.sh).
set +x
set -euo pipefail

mode="${1:-}"
case "$mode" in
  publish | rehearsal | cleanup) ;;
  *) echo "usage: build-support/github-publish.sh publish|rehearsal|cleanup" >&2; exit 2 ;;
esac

cd "$(dirname "$0")/.."

PRODUCTION_REPO="kekrop-lab/kekrop-framework-java"
PRODUCTION_API="https://api.github.com"
REPO="${KEKROP_GITHUB_REPO:-$PRODUCTION_REPO}"
GIT_URL="${KEKROP_GITHUB_GIT_URL:-https://github.com/$REPO.git}"
API_URL="${KEKROP_GITHUB_API_URL:-$PRODUCTION_API}"
BRANCH="master"
PINNED_GITLEAKS="8.30.1"
EXCLUDED_LIST="build-support/publish-excluded-paths.txt"
ACCEPTED_LIST="build-support/publish-accepted.txt"
AUTHOR_NAME="Andrei Lomakin"

# In CI only the production addresses are allowed: the token must never be sent to an address a variable names.
if [ -n "${GITLAB_CI:-}" ] && { [ "$REPO" != "$PRODUCTION_REPO" ] || [ "$GIT_URL" != "https://github.com/$PRODUCTION_REPO.git" ] \
    || [ "$API_URL" != "$PRODUCTION_API" ]; }; then
  echo "Refusing: in CI the repository must be github.com/$PRODUCTION_REPO and the API address $PRODUCTION_API." >&2
  exit 1
fi

# ---- 1. refuse by variable name, before any request -------------------------------------------------------------------
tok="${GITHUB_PUBLISH_TOKEN:-}"
unset GITHUB_PUBLISH_TOKEN
if [ -z "$tok" ]; then
  if [ "$mode" = cleanup ]; then
    echo "after_script: nothing to clean up here, the job could not have written anything: GITHUB_PUBLISH_TOKEN is empty or not available." >&2
    exit 0
  fi
  echo "Refusing to publish: this variable is empty or not available in this pipeline: GITHUB_PUBLISH_TOKEN." >&2
  exit 1
fi
author_email=""

# ---- the version, the refs, the names, from the pipeline --------------------------------------------------------------
pipeline="${CI_PIPELINE_ID:-}"
if [ "$mode" = publish ]; then
  rel_tag="${CI_COMMIT_TAG:-}"
  version="${rel_tag#v}"
  { printf '%s' "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' && [ "$rel_tag" = "v$version" ]; } || {
    echo "Refusing to publish: tag '$rel_tag' is not a well-formed release version (expected vX.Y.Z)." >&2
    exit 1
  }
  source_ref="refs/tags/$rel_tag"
else
  [ -z "${CI_COMMIT_TAG:-}" ] || { echo "Refusing: the rehearsal never runs on a tag pipeline." >&2; exit 1; }
  printf '%s' "$pipeline" | grep -Eq '^[0-9]+$' || { echo "Refusing: CI_PIPELINE_ID is not a number." >&2; exit 1; }
  branch="${CI_COMMIT_BRANCH:-}"
  case "$branch" in
    "$BRANCH") version="0.0.0-rehearsal.$pipeline" ;;
    chore/release-v[0-9]*.[0-9]*.[0-9]*)
      version="${branch#chore/release-v}"
      printf '%s' "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "Refusing: '$branch' is not a release branch name." >&2; exit 1; }
      ;;
    *) echo "Refusing: the rehearsal runs on master or on a chore/release-vX.Y.Z branch, not on '$branch'." >&2; exit 1 ;;
  esac
  rel_tag="v$version"
  source_ref="${CI_COMMIT_SHA:-HEAD}"
  rehearsal_ref="refs/rehearsal/$pipeline"
  # The tag name of the draft Release: unique to this pipeline, so a delete can never touch another one.
  case "$version" in
    *rehearsal*) draft_tag="v$version" ;;
    *) draft_tag="v$version-rehearsal.$pipeline" ;;
  esac
fi

# ---- scratch directory, credential files, git and API wrappers ---------------------------------------------------------
umask 077
work="$(mktemp -d)"
# Whatever happens from here on (a failed command under set -e, TERM, INT), the scratch directory with the credential files in
# it is removed; the later traps (finish, the cleanup mode) take this one over.
trap 'rm -rf "$work"' EXIT
trap 'exit 143' TERM INT
mkdir "$work/hdr" "$work/classes"
# The two helper programs are compiled once (each call of the source launcher would compile again).
javac -nowarn -proc:none -d "$work/classes" build-support/GithubApi.java build-support/PublishScan.java \
  || { echo "Cannot compile the helper programs build-support/GithubApi.java and PublishScan.java (a JDK is needed)." >&2; exit 1; }
printf '%s\n' "Authorization: Bearer $tok" > "$work/hdr/github"
# git asks for the user name and the password through this script; it answers only for the host of the repository.
# (pwd -W gives the path in the form a native git on Windows understands; elsewhere pwd -W fails and pwd is used.)
askpass="$(cd build-support && { pwd -W 2>/dev/null || pwd; })/github-askpass.sh"
[ -x "$askpass" ] || { echo "The askpass script build-support/github-askpass.sh is missing or not executable." >&2; exit 1; }
gh_host="${GIT_URL#*://}"
gh_host="${gh_host%%/*}"
git init --bare -q "$work/pub.git"
git --git-dir="$work/pub.git" config gc.auto 0
git --git-dir="$work/pub.git" config core.autocrlf false
mkdir -p "$work/pub.git/objects/info"
printf '%s\n' "$(git rev-parse --path-format=absolute --git-common-dir)/objects" > "$work/pub.git/objects/info/alternates"

# git against GitHub: the credential comes from the environment of this one command, through askpass, which answers only for the
# host of the repository; no credential helper and no redirect is followed (the token could go to another host).
gh() {
  KEKROP_GH_TOKEN="$tok" KEKROP_GH_HOST="$gh_host" GIT_ASKPASS="$askpass" GIT_TERMINAL_PROMPT=0 \
    GIT_HTTP_LOW_SPEED_LIMIT=1000 GIT_HTTP_LOW_SPEED_TIME=120 \
    git --git-dir="$work/pub.git" -c credential.helper= -c http.followRedirects=false "$@"
}
pg() { git --git-dir="$work/pub.git" "$@"; }
# The index commands (ls-files, update-index, checkout-index) need a work tree even in a scratch repository; it is the directory
# the scan reads, and it only ever receives what checkout-index writes from the temporary index.
pgi() { git --git-dir="$work/pub.git" -c core.bare=false --work-tree="$work/tree" "$@"; }
api() {
  local cmd="$1"
  shift
  java -cp "$work/classes" GithubApi "$cmd" --api-url "$API_URL" --repo "$REPO" --header-file "$work/hdr/github" "$@"
}
kv() { sed -n "s/^$1=//p" | head -n 1; }

# ---- the cleanup of a rehearsal: its ref and its draft Release, named with this pipeline id, nothing else ---------------
# Returns non-zero, naming what is left behind, when a delete fails.
rehearsal_cleanup() {
  local rc=0 refs_out lsrc
  set +e
  refs_out="$(gh ls-remote "$GIT_URL" "$rehearsal_ref" 2>/dev/null)"
  lsrc=$?
  if [ "$lsrc" -ne 0 ]; then
    echo "THE JOB MAY HAVE LEFT A REF BEHIND: could not ask GitHub whether $rehearsal_ref exists in $REPO; a person must check and delete it." >&2
    rc=1
  elif [ -n "$refs_out" ]; then
    if gh push --quiet "$GIT_URL" --delete "$rehearsal_ref" >/dev/null 2>&1; then
      echo "Deleted the rehearsal ref $rehearsal_ref."
    else
      echo "THE JOB LEFT A REF BEHIND: $rehearsal_ref in $REPO could not be deleted; a person must delete it." >&2
      rc=1
    fi
  fi
  if ! api release-delete-draft "$draft_tag" > "$work/cleanup.out" 2>"$work/cleanup.err"; then
    echo "THE JOB MAY HAVE LEFT A DRAFT RELEASE BEHIND: the draft Release of tag $draft_tag in $REPO could not be deleted; a person must delete it." >&2
    rc=1
  elif [ "$(kv deleted < "$work/cleanup.out")" != 0 ]; then
    echo "Deleted the draft Release of tag $draft_tag."
  fi
  set -e
  return "$rc"
}

if [ "$mode" = cleanup ]; then
  trap 'rm -rf "$work"' EXIT
  rehearsal_cleanup || exit 1
  exit 0
fi

armed=""
finish() {
  status=$?
  trap - EXIT
  set +e
  if [ "$mode" = rehearsal ] && [ -n "$armed" ]; then
    rehearsal_cleanup || status=1
  fi
  rm -rf "$work"
  exit "$status"
}
on_signal() {
  echo "Interrupted: cleaning up." >&2
  exit 143
}
trap finish EXIT
trap on_signal TERM INT

fail() {
  echo "$*" >&2
  exit 1
}

# ---- 2. the published tree, from the tagged commit, with a temporary index ----------------------------------------------
src_commit="$(git rev-parse --verify "$source_ref^{commit}")" || fail "Cannot resolve $source_ref to a commit."
if [ "$mode" = publish ] && [ -n "${CI_COMMIT_SHA:-}" ] && [ "$CI_COMMIT_SHA" != "$src_commit" ]; then
  fail "The tag $rel_tag points to $src_commit, not to the commit of this pipeline ($CI_COMMIT_SHA): refusing."
fi
idx="$work/index"
mkdir "$work/tree"
export GIT_INDEX_FILE="$idx"
pgi read-tree "$src_commit"
# A path with a control character (a newline, a tab ...) would break the lists and the map that the scan reads: it is never published.
# The list goes through a file: in a pipe an early match of `grep -q` could kill the writer and, under pipefail, read as no match.
pgi ls-files -z > "$work/paths"
if LC_ALL=C grep -zq '[[:cntrl:]]' "$work/paths"; then
  fail "A path of the tree of $rel_tag holds a control character, which is never published (git shows it quoted): $(pgi -c core.quotePath=false ls-files | grep '^"' | head -n 3 | tr '\n' ' ')"
fi
[ -f "$EXCLUDED_LIST" ] || fail "The list of excluded paths $EXCLUDED_LIST is missing."
excluded_count=0
while IFS= read -r p || [ -n "$p" ]; do
  case "$p" in "" | "#"*) continue ;; esac
  p="${p%/}"
  [ -n "$(pgi ls-files -z -- ":(literal)$p" | head -c 1)" ] || fail "The excluded path '$p' is not in the tree of $rel_tag: a renamed or removed path must be fixed in $EXCLUDED_LIST before anything is published."
  pgi ls-files -z -- ":(literal)$p" | pgi update-index --force-remove -z --stdin
  [ -z "$(pgi ls-files -z -- ":(literal)$p" | head -c 1)" ] || fail "The excluded path '$p' is still in the index."
  excluded_count=$((excluded_count + 1))
done < "$EXCLUDED_LIST"
[ "$excluded_count" -gt 0 ] || fail "$EXCLUDED_LIST names no path."
# The loop above removes the exact paths from the root. A name of the list deeper in the tree (a CLAUDE.md or an .idea folder in a
# module) or written in another case would pass it, so what is left is checked: no path component equals a name of the list, in any
# case, and no path starts with an entry of the list that has a slash (docs/infra). The path is named; it is no secret.
nested="$(pgi ls-files -z | tr '\0' '\n' | awk -v list="$EXCLUDED_LIST" '
  BEGIN {
    while ((getline line < list) > 0) {
      if (line == "" || line ~ /^#/) continue
      sub(/\/$/, "", line)
      line = tolower(line)
      if (index(line, "/") > 0) prefix[line] = 1; else name[line] = 1
    }
  }
  {
    path = tolower($0)
    for (k in prefix) if (path == k || index(path, k "/") == 1) { print $0; next }
    n = split(path, parts, "/")
    for (i = 1; i <= n; i++) if (parts[i] in name) { print $0; next }
  }')"
[ -z "$nested" ] || fail "A name of $EXCLUDED_LIST is in the tree below the root or in another case; nothing is published until it is removed or the list is changed: $(printf '%s' "$nested" | head -n 5 | tr '\n' ' ')"
tree="$(pgi write-tree)"
# A symbolic link carries a text nobody scans, a submodule a commit id of another repository: neither is published.
bad_modes="$(pgi ls-tree -r -z "$tree" | tr '\0' '\n' | awk '$1 == "120000" || $1 == "160000" { sub(/^[^\t]*\t/, ""); print }')"
[ -z "$bad_modes" ] || fail "The tree holds a symbolic link or a submodule (mode 120000 or 160000), which is never published: $(printf '%s' "$bad_modes" | head -n 5 | tr '\n' ' ')"
pgi checkout-index -a -f -q
# The files the scan reads are exactly the files of the tree that is committed.
tree_files="$(pgi ls-tree -r --name-only -z "$tree" | tr '\0' '\n' | LC_ALL=C sort)"
scanned_files="$(cd "$work/tree" && find . -type f | sed 's|^\./||' | LC_ALL=C sort)"
[ "$tree_files" = "$scanned_files" ] || fail "The files that are scanned are not the files of the tree that would be committed."
# Names are not enough: the bytes the scan reads must be the bytes of the blobs that are committed. checkout-index applies the filters
# of .gitattributes (ident, eol, working-tree-encoding), so each file is hashed as it is, without filters, against its blob.
blob_ids="$(pgi ls-tree -r -z "$tree" | tr '\0' '\n' | LC_ALL=C sort -t "$(printf '\t')" -k2 | awk -F '\t' '{ split($1, a, " "); print a[3] }')"
file_ids="$(cd "$work/tree" && printf '%s\n' "$tree_files" | pg hash-object --no-filters --stdin-paths)"
[ "$blob_ids" = "$file_ids" ] || fail "The bytes that are scanned are not the bytes of the blobs that would be committed (a filter of .gitattributes changes a file on its way to the disk); nothing is published."
unset GIT_INDEX_FILE
echo "Published tree $tree of $rel_tag (commit $src_commit): $excluded_count excluded paths removed, $(find "$work/tree" -type f | wc -l | tr -d ' ') files."
# gitleaks reads an ignore file and `gitleaks:allow` comments from the scanned tree: neither may exist in what is published.
if [ -n "$(find "$work/tree" \( -name .gitleaksignore -o -name .gitleaks.toml \) -print -quit)" ]; then
  fail "The tree holds a .gitleaksignore or .gitleaks.toml: the scan never reads an ignore file from the tree it scans."
fi
[ -f "$work/tree/$ACCEPTED_LIST" ] && [ -f "$work/tree/build-support/gitleaks.toml" ] || fail "The accepted list or the gitleaks configuration is not in the tree."

# ---- 3. the release notes -------------------------------------------------------------------------------------------------
notes="$work/notes.md"
have_notes=""
notes_placeholder=""
gitlab_notes() {
  # exit 0 + the file written = the GitLab Release exists; 20 = there is none; anything else = unknown.
  local gl_api="${KEKROP_GITLAB_API_URL:-${CI_API_V4_URL:-}}"
  [ -n "$gl_api" ] && [ -n "${CI_PROJECT_ID:-}" ] && [ -n "${CI_JOB_TOKEN:-}" ] || {
    echo "Cannot read the GitLab Release of $1: KEKROP_GITLAB_API_URL (or CI_API_V4_URL), CI_PROJECT_ID and CI_JOB_TOKEN are needed." >&2
    return 1
  }
  printf '%s\n' "JOB-TOKEN: $CI_JOB_TOKEN" > "$work/hdr/gitlab"
  java -cp "$work/classes" GithubApi gitlab-notes "$1" --api-url "$gl_api" --project "$CI_PROJECT_ID" --header-file "$work/hdr/gitlab" --out "$notes"
}
if [ "$mode" = publish ]; then
  rc=0
  gitlab_notes "$rel_tag" || rc=$?
  case "$rc" in
    0) have_notes="the GitLab Release of $rel_tag" ;;
    20)
      if [ "$(git for-each-ref --format='%(objecttype)' "refs/tags/$rel_tag")" = tag ]; then
        git for-each-ref --format='%(contents)' "refs/tags/$rel_tag" > "$notes"
        have_notes="the annotated message of tag $rel_tag (there is no GitLab Release for it)"
      fi
      ;;
    *) fail "Cannot read the release notes of $rel_tag: nothing is pushed." ;;
  esac
  if [ -z "$(tr -d '[:space:]' 2>/dev/null < "$notes" || true)" ]; then
    printf 'Release %s.\n' "$rel_tag" > "$notes"
    have_notes="${have_notes:+$have_notes, but it is empty: }the one-line text 'Release $rel_tag.'"
  fi
else
  # The rehearsal has no tag: it reads the notes of the version when a GitLab Release exists for it, and says so when not.
  rc=0
  case "$version" in
    *rehearsal*) rc=20 ;;
    *) gitlab_notes "$rel_tag" || rc=$? ;;
  esac
  case "$rc" in
    0) have_notes="the GitLab Release of $rel_tag" ;;
    20) echo "Rehearsal: there are no release notes for $rel_tag yet (no GitLab Release); the draft Release gets a one-line text, which is scanned too." ;;
    *) fail "Cannot read the release notes of $rel_tag: nothing is pushed." ;;
  esac
  if [ -z "$have_notes" ]; then
    printf 'Rehearsal of %s (pipeline %s). Not a release.\n' "$rel_tag" "$pipeline" > "$notes"
    notes_placeholder=1
  fi
fi
[ -z "$have_notes" ] || echo "Release notes: $have_notes."

# ---- 4. the scan -----------------------------------------------------------------------------------------------------------
command -v gitleaks >/dev/null 2>&1 || fail "gitleaks is not in this image: a missing scanner is never read as a clean scan."
[ "$(gitleaks version 2>/dev/null)" = "$PINNED_GITLEAKS" ] || fail "gitleaks is not the pinned version $PINNED_GITLEAKS: refusing to scan with another one."
cat > "$work/gitleaks.tmpl" <<'EOF'
{{ range . }}{{ .File }}	{{ .StartLine }}	{{ .RuleID }}	{{ printf "%q" .Secret }}
{{ end }}
EOF
# --exit-code 0: the report, not the exit status, carries the findings, so a non-zero status can only be a failed scan.
# --ignore-gitleaks-allow: an inline `gitleaks:allow` comment can not silence a line. The report (with the secrets in it) lives
# in the scratch directory and is removed with it; the log of the scanner is not shown unless the scan itself failed.
run_gitleaks() { # <directory to scan> <report file>
  ( cd "$1" && gitleaks dir . --no-banner --log-level error --exit-code 0 --ignore-gitleaks-allow --max-decode-depth 2 \
      --config "$work/tree/build-support/gitleaks.toml" \
      --report-format template --report-template "$work/gitleaks.tmpl" --report-path "$2" ) > "$work/gitleaks.log" 2>&1 \
    || { echo "The secret scanner failed (it is never read as a clean scan):" >&2; head -n 20 "$work/gitleaks.log" >&2; exit 1; }
  [ -f "$2" ] || fail "The secret scanner wrote no report: it is never read as a clean scan."
}
run_gitleaks "$work/tree" "$work/gitleaks.txt"
# The proof of reading. gitleaks skips files by their path and by what their first bytes look like, so the scan does not rely on a
# list of those cases: every plain-text file is copied under a neutral name with a canary as its first line, gitleaks runs over
# the copy, and a file whose canary it did not report was not read (PublishScan: `unscanned-file`). A file that is not plain text
# is `unscanned-file` too. The findings of the copy are mapped back to the original path and line.
java -cp "$work/classes" PublishScan prepare --tree "$work/tree" --out "$work/prep" || fail "Cannot prepare the copy for the proof of reading."
run_gitleaks "$work/prep/copy" "$work/gitleaks-copy.txt"
scan_args=(scan --tree "$work/tree" --accepted "$ACCEPTED_LIST" --gitleaks-report "$work/gitleaks.txt"
  --gitleaks-copy-report "$work/gitleaks-copy.txt" --copy-map "$work/prep/map.txt")
if [ -n "$have_notes" ] || [ -n "$notes_placeholder" ]; then
  # The notes (the draft text of a rehearsal too) are scanned by the same two parts: gitleaks over the text (alone in a directory), the project's own rules over it.
  # The notes get the canary first line like the files of the tree, and PublishScan requires it in the report.
  mkdir "$work/notes-dir"
  { printf 'KEKROPCANARY%08d\n' 0; cat "$notes"; } > "$work/notes-dir/notes.txt"
  run_gitleaks "$work/notes-dir" "$work/gitleaks-notes.txt"
  scan_args+=(--notes "$notes" --gitleaks-notes-report "$work/gitleaks-notes.txt")
fi
java -cp "$work/classes" PublishScan "${scan_args[@]}" || fail "The scan found something: nothing was pushed."

# ---- 5. ask GitHub (read-only, three outcomes) -------------------------------------------------------------------------------
api repo > "$work/repo.out" || fail "Cannot read the repository $REPO on GitHub: nothing was pushed or created."
# The identity of the commit: the GitHub no-reply address of the owner of the token, built from what the API says. An answer
# that cannot be read or does not have the shape of a numeric id and a GitHub login fails the job before anything is written.
api user > "$work/user.out" || fail "Cannot read who owns the token: nothing was pushed or created."
user_id="$(kv id < "$work/user.out")"
user_login="$(kv login < "$work/user.out")"
printf '%s' "$user_id" | grep -Eq '^[0-9]{1,15}$' && printf '%s' "$user_login" | grep -Eq '^[A-Za-z0-9]([A-Za-z0-9-]{0,37}[A-Za-z0-9])?$' \
  || fail "The answer to 'who owns the token' is not a numeric id and a GitHub login: nothing was pushed or created."
author_email="$user_id+$user_login""@users.noreply.github.com"
rm -f "$work/user.out"
default_branch="$(kv default_branch < "$work/repo.out")"
[ "$(kv push < "$work/repo.out")" = true ] || fail "The token has no push permission on $REPO: nothing was pushed or created."
refs_out="$(gh ls-remote "$GIT_URL" 2>"$work/ls.err")" || fail "Cannot answer the question 'which refs does $REPO hold' (git ls-remote failed, e.g. an unreachable host or a rejected credential): nothing was pushed or created."
tip="$(printf '%s\n' "$refs_out" | awk -v r="refs/heads/$BRANCH" '$2 == r { print $1 }')"
has_heads="$(printf '%s\n' "$refs_out" | awk '$2 ~ /^refs\/heads\// { print "yes"; exit }')"
tag_sha=""
release_present=""
if [ "$mode" = publish ]; then
  tag_sha="$(printf '%s\n' "$refs_out" | awk -v r="refs/tags/$rel_tag" '$2 == r { print $1 }')"
  # The third question, asked before anything is written (INFRA-PUBLICATION-37): is there a Release for the tag?
  rc=0
  api release-get "$rel_tag" > "$work/rel.out" || rc=$?
  case "$rc" in
    0) release_present=yes ;;
    20) ;;
    *) fail "Cannot answer the question 'is there a Release for $rel_tag': nothing was pushed or created." ;;
  esac
fi
if [ "$mode" = publish ] && [ -n "$has_heads" ] && [ "$default_branch" != "$BRANCH" ]; then
  fail "The default branch of $REPO is '$default_branch', not $BRANCH. Nothing was pushed. Set the default branch to $BRANCH in the repository settings of github.com/$REPO (Settings, Branches); the token cannot change settings."
fi

author_env() {
  GIT_AUTHOR_NAME="$AUTHOR_NAME" GIT_AUTHOR_EMAIL="$author_email" GIT_COMMITTER_NAME="$AUTHOR_NAME" GIT_COMMITTER_EMAIL="$author_email" "$@"
}
fetch_tip() {
  gh fetch --quiet --no-tags "$GIT_URL" "+refs/heads/$BRANCH:refs/gh/master" || fail "Cannot fetch the tip of $BRANCH from $REPO: nothing was pushed or created."
}

# ---- 6/7. publish ------------------------------------------------------------------------------------------------------------
if [ "$mode" = publish ]; then
  commit=""
  if [ -n "$tag_sha" ]; then
    gh fetch --quiet --no-tags "$GIT_URL" "+refs/tags/$rel_tag:refs/gh/tag" || fail "Cannot fetch tag $rel_tag from $REPO: nothing was pushed or created."
    existing_tree="$(pg rev-parse --verify "refs/gh/tag^{tree}")" || fail "Tag $rel_tag on $REPO does not point to a commit."
    [ "$existing_tree" = "$tree" ] || fail "Tag $rel_tag already exists on $REPO with ANOTHER tree ($existing_tree, this release builds $tree). It is never overwritten; nothing was pushed or created."
    commit="$(pg rev-parse "refs/gh/tag^{commit}")"
    echo "Tag $rel_tag is already on $REPO at commit $commit with this tree: no commit and no push."
  else
    parent=""
    if [ -n "$tip" ]; then
      fetch_tip
      parent="$(pg rev-parse refs/gh/master)"
      if [ "$(pg log -1 --format=%s "$parent")" = "Release $rel_tag" ]; then
        [ "$(pg rev-parse "$parent^{tree}")" = "$tree" ] || fail "The tip of $BRANCH on $REPO is already 'Release $rel_tag' but with another tree: it is not touched, nothing was pushed or created."
        commit="$parent"
        echo "The tip of $BRANCH ($parent) already is 'Release $rel_tag' with this tree: reusing it, no second commit."
      fi
    fi
    if [ -z "$commit" ]; then
      if [ -n "$parent" ]; then
        commit="$(author_env git --git-dir="$work/pub.git" commit-tree "$tree" -p "$parent" -m "Release $rel_tag")"
      else
        commit="$(author_env git --git-dir="$work/pub.git" commit-tree "$tree" -m "Release $rel_tag")"
      fi
      echo "Pushing commit $commit (one commit, parent: ${parent:-none}) and tag $rel_tag to $BRANCH of $REPO."
      gh push --quiet --atomic "$GIT_URL" "$commit:refs/heads/$BRANCH" "$commit:refs/tags/$rel_tag" || fail "The push failed: nothing is lost, a re-run completes what is missing."
    else
      echo "Pushing tag $rel_tag at commit $commit to $REPO."
      gh push --quiet "$GIT_URL" "$commit:refs/tags/$rel_tag" || fail "The push of the tag failed: a re-run completes what is missing."
    fi
  fi
  # The default branch must be master (INFRA-PUBLICATION-41); an empty repository got its first branch just now.
  api repo > "$work/repo.out" || fail "Cannot read the default branch of $REPO after the push."
  default_branch="$(kv default_branch < "$work/repo.out")"
  [ "$default_branch" = "$BRANCH" ] || fail "The default branch of $REPO is '$default_branch', not $BRANCH. The commit and the tag are pushed. Set the default branch to $BRANCH in the repository settings of github.com/$REPO (Settings, Branches), then run the job again; the token cannot change settings."
  # The Release: created only when the question above found it missing.
  if [ -n "$release_present" ]; then
    echo "The GitHub Release of $rel_tag already exists: nothing to create."
  else
    api release-create "$rel_tag" --name "$rel_tag" --body-file "$notes" > "$work/rel.out" || fail "Creating the GitHub Release of $rel_tag failed; the commit and the tag are pushed, a re-run creates the Release."
    echo "Created the GitHub Release of $rel_tag (id $(kv id < "$work/rel.out"))."
  fi
  api release-get "$rel_tag" > "$work/rel.out" || fail "The GitHub Release of $rel_tag cannot be read back."
  echo "Done: $REPO holds $rel_tag at commit $commit with its Release, default branch $default_branch."
  exit 0
fi

# ---- 6/7. rehearsal ----------------------------------------------------------------------------------------------------------
# The real tree was built, scanned and compared above, here, in the scratch repository: it is NOT sent. What goes to GitHub is a
# placeholder commit with one file, REHEARSAL, and no code of ours: objects pushed to a public repository stay reachable by their id
# after the ref is deleted, and a rehearsal must not publish a release before it is one. The placeholder goes to a ref outside
# refs/heads (it never writes a branch or a tag: the first branch pushed into an empty repository would become its default and
# could not be deleted); the network, the credential, the push right and the delete are what it proves. It is read back and deleted.
parent=""
if [ -n "$tip" ]; then
  fetch_tip
  parent="$(pg rev-parse refs/gh/master)"
fi
placeholder_blob="$(printf 'Rehearsal of %s, pipeline %s. Not a release: this commit is deleted at the end of the job.\n' "$rel_tag" "$pipeline" | pg hash-object -w --stdin)"
placeholder_tree="$(printf '100644 blob %s\tREHEARSAL\n' "$placeholder_blob" | pg mktree)"
if [ -n "$parent" ]; then
  commit="$(author_env git --git-dir="$work/pub.git" commit-tree "$placeholder_tree" -p "$parent" -m "Rehearsal $rel_tag")"
else
  commit="$(author_env git --git-dir="$work/pub.git" commit-tree "$placeholder_tree" -m "Rehearsal $rel_tag")"
fi
echo "Rehearsal: the real tree $tree ($(printf '%s\n' "$tree_files" | wc -l | tr -d ' ') files) was built, scanned and compared locally and is NOT sent."
echo "Rehearsal: pushing the placeholder commit $commit (one file, parent: ${parent:-none}) to $rehearsal_ref of $REPO."
armed=1
gh push --quiet "$GIT_URL" "$commit:$rehearsal_ref" || fail "The rehearsal push failed."
gh fetch --quiet --no-tags "$GIT_URL" "+$rehearsal_ref:refs/gh/rehearsal" || fail "Cannot read the rehearsal ref back from GitHub."
[ "$(pg rev-parse refs/gh/rehearsal)" = "$commit" ] || fail "The commit GitHub holds is not the commit that was built."
[ "$(pg rev-parse "refs/gh/rehearsal^{tree}")" = "$placeholder_tree" ] || fail "The tree GitHub holds is not the placeholder tree that was built."
[ "$(pg rev-list --count refs/gh/rehearsal ^refs/gh/master 2>/dev/null || echo 1)" = 1 ] || fail "The rehearsal pushed more than one new commit."
echo "Rehearsal: read back from GitHub: commit $commit, tree $placeholder_tree, one new commit."
if [ -n "$has_heads" ]; then
  echo "Rehearsal: the default branch of $REPO is '$default_branch' (a release needs: $BRANCH)."
  api release-create "$draft_tag" --name "Rehearsal $rel_tag (pipeline $pipeline)" --body-file "$notes" --draft --target "$default_branch" > "$work/rel.out" \
    || fail "Creating the draft Release failed."
  echo "Rehearsal: created the draft Release $draft_tag (id $(kv id < "$work/rel.out")); it is deleted at the end."
else
  echo "Rehearsal: $REPO is empty: it has no default branch yet, and the Release part was NOT rehearsed (a draft Release needs a commit in the repository)."
fi
exit 0
