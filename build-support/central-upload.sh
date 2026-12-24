#!/usr/bin/env bash
# The body of the CI jobs central-publish and central-rehearsal (Task #1056): builds the signed release set and sends
# it to Maven Central as ONE deployment through central-publishing-maven-plugin, checks what was really sent, and only
# then lets it be published.
#
#   build-support/central-upload.sh publish     tag pipeline vX.Y.Z, played by hand for a release chosen for Maven
#                                               Central: the real upload; it stops at "validated" unless
#                                               CENTRAL_AUTO_PUBLISH is exactly "true", and then the script itself
#                                               publishes, see below
#   build-support/central-upload.sh rehearsal   the same under the version 0.0.0-rehearsal.<pipeline id>: it never
#                                               reaches the publish call, and drops its deployment at the end of the
#                                               job, also after a failure or a cancel
#   build-support/central-upload.sh cleanup     the `after_script` of both jobs (it also runs after a cancel): drops the
#                                               deployment that is still armed in the id file, if any
#
# The publish mode refuses, before it builds or uploads anything, a tag whose version is not the one the documents
# show (read by CheckReadmes.java --shown-version): a reader copies kekrop.version from them, so they name the newest
# version on Maven Central. A version already on Central ends green first, whatever the documents show.
#
# The plugin ALWAYS uploads user-managed (autoPublish is false in the profile, there is no switch), so the portal never
# publishes by itself. The build runs ONCE, with the upload. After the portal validated the deployment, the bundle the
# plugin really sent (target/.../central-bundle.zip) is unpacked and the three guards (CheckPublishedMetadata,
# CheckPublishedPoms, CheckPublishedArtifacts --verify with the real `gpg`) run over it. Only when they pass does the
# publish mode, with CENTRAL_AUTO_PUBLISH exactly "true", call the portal API to publish (CentralPortal publish). When
# a guard fails, both modes drop the deployment and the job is red.
#
# The deployment id is written to the id file (.central-deployment-id in the checkout, not a secret, never an artifact)
# as "<pipeline id> <job id> <deployment id>" the moment the plugin logs it. The id file IS the state: while it exists,
# the deployment is armed and must be dropped when the job ends, however it ends. It is removed (disarmed) by one
# command, and nothing else decides:
#   - rehearsal: armed from the id until the drop succeeded;
#   - publish: armed from the id until the guards passed, by one `rm` (after that the deployment is the person's to
#     publish or drop, so no cancel can drop it); a failed upload build is dropped too, unless the portal reports FAILED
#     (kept for support).
# The exit trap drops what is armed on a normal end and on TERM/INT; `cleanup` (after_script) does the same after a
# cancel that killed the script before its trap could run, and refuses an id file of another pipeline or job (it only
# removes it). Both are idempotent (a successful drop removes the file). A cancel in the short window before the plugin
# logged the id leaves a deployment that nothing can find: the Portal API has no way to list deployments or to find one
# by its name, only by id. The after_script has RUNNER_AFTER_SCRIPT_TIMEOUT (set in .gitlab-ci.yml, longer than the
# drop wait below); when the wait runs out, the deployment stays in the portal and the log says so.
#
# Run from the checkout root. Needs, as environment variables: SIGNING_KEY (base64 of the armored private key),
# SIGNING_KEY_PASSPHRASE, CENTRAL_TOKEN_USERNAME, CENTRAL_TOKEN_PASSWORD, and the GitLab CI variables
# CI_COMMIT_TAG (publish) or CI_PIPELINE_ID (rehearsal). Missing variables are refused before Maven starts.
# Optional: CENTRAL_AUTO_PUBLISH, read by the publish mode only. KEKROP_CENTRAL_BASE_URL / KEKROP_CENTRAL_REPO_URL
# redirect the portal and the repository check to another address (the local proof against a fake portal); in CI
# (GITLAB_CI set) any address other than the production ones is refused, so the token can not be sent elsewhere.
#
# Credentials: the signing key reaches Maven through the environment; the portal token is taken out of the environment
# at the start and handed only to the commands that need it (the portal calls and the upload build), as a prefix
# assignment, never as an argument. The generated settings file (outside the checkout) holds
# `${env.CENTRAL_TOKEN_USERNAME}` / `${env.CENTRAL_TOKEN_PASSWORD}` references, never a value. Nothing secret is
# printed or written into the checkout.
set -euo pipefail

mode="${1:-}"
case "$mode" in
  publish | rehearsal | cleanup) ;;
  *) echo "usage: build-support/central-upload.sh publish|rehearsal|cleanup" >&2; exit 2 ;;
esac

cd "$(dirname "$0")/.."

GROUP_ID="org.kekrop.framework"
ROOT_ARTIFACT_ID="kekrop-framework"
PRODUCTION_PORTAL="https://central.sonatype.com"
PRODUCTION_REPO="https://repo1.maven.org/maven2"
PORTAL_URL="${KEKROP_CENTRAL_BASE_URL:-$PRODUCTION_PORTAL}"
REPO_URL="${KEKROP_CENTRAL_REPO_URL:-$PRODUCTION_REPO}"
# How long a drop waits for a deployment that is still PENDING or VALIDATING (bounded).
DROP_WAIT_SECONDS="${CENTRAL_DROP_WAIT_SECONDS:-600}"
idfile="${CI_PROJECT_DIR:-$PWD}/.central-deployment-id"

# In CI only the production addresses are allowed: the token must never be sent to an address a variable names.
if [ -n "${GITLAB_CI:-}" ] && { [ "$PORTAL_URL" != "$PRODUCTION_PORTAL" ] || [ "$REPO_URL" != "$PRODUCTION_REPO" ]; }; then
  echo "Refusing: in CI the portal address must be $PRODUCTION_PORTAL and the repository address $PRODUCTION_REPO." >&2
  exit 1
fi

# The portal token leaves the environment here and is handed on explicitly (see `portal` and the upload build).
tok_user="${CENTRAL_TOKEN_USERNAME:-}"
tok_pass="${CENTRAL_TOKEN_PASSWORD:-}"
unset CENTRAL_TOKEN_USERNAME CENTRAL_TOKEN_PASSWORD
portal_args=(--portal-url "$PORTAL_URL" --repo-url "$REPO_URL")
portal() {
  CENTRAL_TOKEN_USERNAME="$tok_user" CENTRAL_TOKEN_PASSWORD="$tok_pass" java build-support/CentralPortal.java "$@" "${portal_args[@]}"
}

# The id file belongs to one pipeline and one job: "<pipeline id> <job id> <deployment id>".
this_pipeline="${CI_PIPELINE_ID:-0}"
this_job="${CI_JOB_ID:-0}"
# Drops one deployment and says first what it waits for and what stays if the wait runs out. Removes the id file on success.
drop_armed() {
  echo "Dropping deployment $1 (user-managed, never published); portal: $PORTAL_URL/publishing/deployments . Waiting up to $DROP_WAIT_SECONDS s for it to settle. If that runs out or the portal refuses, deployment $1 stays in the portal and a person must drop it there."
  if portal drop "$1" --wait-seconds "$DROP_WAIT_SECONDS"; then
    rm -f "$idfile"
    return 0
  fi
  echo "THE JOB LEFT A DEPLOYMENT BEHIND: deployment $1 is still in the portal. A person must drop it at $PORTAL_URL/publishing/deployments." >&2
  return 1
}

# ---- cleanup (after_script): drop what is still armed, for this pipeline and job only -----------------------------------
if [ "$mode" = cleanup ]; then
  if [ ! -s "$idfile" ]; then
    echo "after_script: no deployment is armed, nothing to drop."
    exit 0
  fi
  read -r rec_pipeline rec_job rec_id < "$idfile" || true
  if [ "$rec_pipeline" != "$this_pipeline" ] || [ "$rec_job" != "$this_job" ]; then
    echo "after_script: the id file belongs to pipeline $rec_pipeline job $rec_job, not to this one ($this_pipeline, $this_job); removed, nothing dropped."
    rm -f "$idfile"
    exit 0
  fi
  if [ -z "$tok_user" ] || [ -z "$tok_pass" ]; then
    echo "after_script: deployment $rec_id is armed but the portal token is not available; a person must drop it at $PORTAL_URL/publishing/deployments." >&2
    exit 1
  fi
  drop_armed "$rec_id" || exit 1
  exit 0
fi

# ---- 1. the version -------------------------------------------------------------------------------------------
if [ "$mode" = publish ]; then
  tag="${CI_COMMIT_TAG:-}"
  version="${tag#v}"
  echo "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' && [ "$tag" = "v$version" ] || {
    echo "Refusing to publish: tag '$tag' is not a well-formed release version (expected vX.Y.Z)." >&2
    exit 1
  }
else
  [ -z "${CI_COMMIT_TAG:-}" ] || { echo "Refusing: the rehearsal never runs on a tag pipeline." >&2; exit 1; }
  echo "${CI_PIPELINE_ID:-}" | grep -Eq '^[0-9]+$' || { echo "Refusing: CI_PIPELINE_ID is not a number." >&2; exit 1; }
  version="0.0.0-rehearsal.${CI_PIPELINE_ID}"
fi

# ---- 2. refuse before Maven starts when a variable is missing (names only, never values) -----------------------
missing=""
[ -n "$tok_user" ] || missing="$missing CENTRAL_TOKEN_USERNAME"
[ -n "$tok_pass" ] || missing="$missing CENTRAL_TOKEN_PASSWORD"
for name in SIGNING_KEY SIGNING_KEY_PASSPHRASE; do
  [ -n "${!name:-}" ] || missing="$missing $name"
done
if [ -n "$missing" ]; then
  echo "Refusing to upload: these variables are empty or not available in this pipeline:$missing." >&2
  exit 1
fi
MAVEN_GPG_KEY="$(printf '%s' "$SIGNING_KEY" | base64 -d)" || { echo "Refusing to upload: SIGNING_KEY is not valid base64." >&2; exit 1; }
[ -n "$MAVEN_GPG_KEY" ] || { echo "Refusing to upload: SIGNING_KEY decodes to nothing." >&2; exit 1; }
MAVEN_GPG_PASSPHRASE="$SIGNING_KEY_PASSPHRASE"
export MAVEN_GPG_KEY MAVEN_GPG_PASSPHRASE

# ---- 3. publishing mode ---------------------------------------------------------------------------------------
# The upload itself is ALWAYS user-managed. Only the publish mode, and only with CENTRAL_AUTO_PUBLISH exactly "true",
# publishes afterwards (step 9). The rehearsal does not read CENTRAL_AUTO_PUBLISH at all.
auto=false
if [ "$mode" = publish ] && [ "${CENTRAL_AUTO_PUBLISH:-}" = true ]; then
  auto=true
fi
[ "$mode" = publish ] || [ "$auto" = false ] || { echo "Internal error: the rehearsal must never publish." >&2; exit 1; }

# ---- 4. working directory outside the checkout, settings file with the server entry ---------------------------------
work="$(mktemp -d)"
log="$work/maven-upload.log"
settings="$work/settings.xml"
[ "$(grep -c '<servers>' .ci/settings.xml)" = 1 ] || { echo "Unexpected .ci/settings.xml: expected one <servers> element." >&2; exit 1; }
sed 's#<servers>#<servers><server><id>central</id><username>${env.CENTRAL_TOKEN_USERNAME}</username><password>${env.CENTRAL_TOKEN_PASSWORD}</password></server>#' \
  .ci/settings.xml > "$settings"
grep -q '<id>central</id>' "$settings" || { echo "The server entry 'central' was not added to the settings file." >&2; exit 1; }

# The id of the armed deployment of THIS pipeline and job (empty when nothing is armed).
armed_id() {
  [ -s "$idfile" ] || return 0
  local p j i
  read -r p j i < "$idfile" || true
  if [ "$p" = "$this_pipeline" ] && [ "$j" = "$this_job" ]; then printf '%s' "$i"; fi
}
# At the end of the job, whatever happened: the armed deployment is dropped; a failed drop makes the job red.
finish() {
  status=$?
  trap - EXIT
  set +e
  id="$(armed_id)"
  if [ -n "$id" ]; then
    drop_armed "$id" || status=1
  fi
  rm -rf "$work"
  exit "$status"
}
on_signal() {
  echo "Interrupted: cleaning up." >&2
  # The upload build runs in its own process group (set -m below): stop all of it, then the exit trap drops what is armed.
  if [ -n "${upload_pid:-}" ]; then
    kill -TERM -- "-$upload_pid" 2>/dev/null || kill -TERM "$upload_pid" 2>/dev/null || true
  fi
  exit 143
}
trap finish EXIT
trap on_signal TERM INT

# ---- 5. is the version already on Maven Central? ---------------------------------------------------------------
set +e
portal published "$GROUP_ID" "$ROOT_ARTIFACT_ID" "$version"
published_rc=$?
set -e
case "$published_rc" in
  0)
    if [ "$mode" = publish ]; then
      echo "Version $version is already on Maven Central: nothing to upload, the job ends here."
      exit 0
    fi
    echo "Refusing: the throwaway version $version is reported as published." >&2
    exit 1
    ;;
  20) echo "Version $version is not on Maven Central: going on." ;;
  *)
    echo "Cannot tell whether version $version is on Maven Central (exit $published_rc): failing, nothing was uploaded." >&2
    exit 1
    ;;
esac

# ---- 6. a release goes to Central only with documents that name it (publish mode) ----------------------------------
# After the already-on-Central check, so a re-run of an older release still ends green; before anything is built.
if [ "$mode" = publish ]; then
  shown="$(java build-support/CheckReadmes.java --shown-version .)" || {
    echo "Refusing to upload: the kekrop.version the documents show cannot be read." >&2
    exit 1
  }
  if [ "$shown" != "$version" ]; then
    echo "Refusing to upload: the documents show kekrop.version $shown, the tag is version $version. A release for Maven Central raises kekrop.version before the tag; a release that does not is not sent there." >&2
    exit 1
  fi
fi

# ---- 7. the build and the upload: one deployment through the plugin, then wait for VALIDATED -----------------------
# Runs in the background and is waited for, so a TERM reaches the trap at once. Each log line is copied to the log file
# and the deployment id is armed in the id file the moment the plugin prints it. `-Dmaven.install.skip=true`: the
# release set is never installed into the shared Maven cache of the runner.
echo "Building and uploading version $version to Maven Central (always user-managed)."
rm -f "$idfile"
upload_args=()
[ "$PORTAL_URL" = "$PRODUCTION_PORTAL" ] || upload_args+=(-Dkekrop.central.baseUrl="$PORTAL_URL")
upload_build() {
  CENTRAL_TOKEN_USERNAME="$tok_user" CENTRAL_TOKEN_PASSWORD="$tok_pass" \
    mvn -B -ntp -s "$settings" -Prelease-artifacts,release-signing,central-publishing -DskipTests -Dinvoker.skip=true \
        -Dmaven.install.skip=true -Drevision="$version" ${upload_args[@]+"${upload_args[@]}"} clean deploy 2>&1 \
    | while IFS= read -r line; do
        printf '%s\n' "$line"
        printf '%s\n' "$line" >> "$log"
        case "$line" in
          *"deploymentId: "*)
            armed="$(printf '%s' "$line" | sed -n 's/.*deploymentId: \([0-9A-Za-z-]*\).*/\1/p')"
            if [ -n "$armed" ]; then
              printf '%s %s %s\n' "$this_pipeline" "$this_job" "$armed" > "$idfile.tmp" && mv "$idfile.tmp" "$idfile"
            fi
            ;;
        esac
      done
}
set -m
upload_build &
upload_pid=$!
set +m
if ! wait "$upload_pid"; then
  # The deployment, if its id was logged, is armed and the exit trap drops it. Only a FAILED one is kept for support
  # (publish mode); any other state, or an unreadable one, could still turn VALIDATED later with no check behind it.
  had_id="$(armed_id)"
  if [ "$mode" = publish ] && [ -n "$(armed_id)" ] && [ "$(portal status "$(armed_id)" 2>/dev/null || echo unknown)" = FAILED ]; then
    echo "The upload build failed and the portal reports deployment $(armed_id) as FAILED: it is kept in the portal for diagnosis." >&2
    rm -f "$idfile"
  fi
  if [ -z "$had_id" ] && grep -q 'Uploaded bundle successfully' "$log" 2>/dev/null; then
    echo "The upload succeeded but no deployment id was captured, so nothing can be dropped. A person must check $PORTAL_URL/publishing/deployments." >&2
  fi
  echo "The upload build failed." >&2
  exit 1
fi
[ -n "$(armed_id)" ] || { echo "The upload build succeeded but no deployment id was captured: a person must check $PORTAL_URL/publishing/deployments." >&2; exit 1; }
# From here the deployment is armed (uploaded and validated, not yet checked) until the guards pass.

# ---- 8. what was really uploaded: unpack the bundle and run the three guards over it ---------------------------------
# The guards read the bundle the plugin sent (checksums included), not a second build, so they speak for exactly what
# can be published. A failure drops the deployment (exit trap) and fails the job; nothing was published before this.
bundle="$(find . -path ./.git -prune -o -name central-bundle.zip -print | head -n 1)"
if [ -z "$bundle" ]; then
  echo "No central-bundle.zip found after the upload; the deployment is dropped." >&2
  exit 1
fi
bundle_repo="$work/bundle-repo"
mkdir -p "$bundle_repo"
bundle_abs="$PWD/$bundle"
(cd "$bundle_repo" && jar xf "$bundle_abs")
gnupg_home="$work/gnupg"
mkdir "$gnupg_home" && chmod 700 "$gnupg_home"
# The public half of the signing key is what `gpg --verify` needs; the armored key goes in through stdin only.
printf '%s\n' "$MAVEN_GPG_KEY" | GNUPGHOME="$gnupg_home" gpg --batch --quiet --import 2>/dev/null || {
  echo "Cannot import the signing key into the verification keyring (is gpg in the image?). Nothing is published; the deployment is dropped." >&2
  exit 1
}
if ! {
  java build-support/CheckPublishedMetadata.java . "$bundle_repo" \
    && java build-support/CheckPublishedPoms.java "$bundle_repo" \
    && GNUPGHOME="$gnupg_home" java build-support/CheckPublishedArtifacts.java "$bundle_repo" --verify
}; then
  echo "A check of the uploaded bundle failed. Nothing is published; the exit cleanup drops the deployment now." >&2
  exit 1
fi
echo "The bundle the plugin sent passed all checks ($(find "$bundle_repo" -type f | wc -l | tr -d ' ') files, every signature verified)."

id="$(armed_id)"
if [ "$mode" = rehearsal ]; then
  echo "Rehearsal $version: the portal validated deployment ${id:-<unknown>}; the cleanup drops it now. Nothing becomes public."
  exit 0
fi
# From here the deployment is the person's: ONE command disarms it, so no cancel or later failure can drop it.
rm -f "$idfile"

# ---- 9. publishing, publish mode only -------------------------------------------------------------------------------
# Reached only after validation and passed guards. The final guard inside CentralPortal.java refuses any version that is
# not X.Y.Z, so a rehearsal version can not publish even if this branch were reached by mistake.
echo ""
if [ "$auto" = true ]; then
  [ -n "$id" ] || { echo "CENTRAL_AUTO_PUBLISH is true but no deployment id was found in the Maven log: nothing was published; a person can press Publish at $PORTAL_URL/publishing/deployments." >&2; exit 1; }
  echo "CENTRAL_AUTO_PUBLISH is true: publishing deployment $id (version $version) through the portal API."
  portal publish "$id" "$version" || { echo "The automatic publish failed; the deployment stays VALIDATED and a person can press Publish at $PORTAL_URL/publishing/deployments." >&2; exit 1; }
  echo "Version $version is being published by the portal (deployment $id); it appears on Maven Central after the portal finished PUBLISHING."
else
  state="$(portal status "$id" 2>/dev/null || echo unknown)"
  echo "Version $version, deployment ${id:-<unknown>} (portal state: $state) is VALIDATED and NOT PUBLIC yet."
  echo "To publish it: open $PORTAL_URL/publishing/deployments , find the deployment of '$version' and press 'Publish'."
  echo "To discard it instead: press 'Drop' there."
fi
