#!/usr/bin/env bash
# Copies what the maven-invoker sandboxes downloaded (every module's target/it-repo) into the seed
# repository named by KEKROP_INVOKER_SEED_REPO, so the next run serves it from disk instead of Maven
# Central (INFRA-BUILD-6). Idempotent: existing files are kept, the project's own org/kekrop artifacts
# and Maven's per-repository bookkeeping files are left out. Does nothing when the variable is unset.
set -euo pipefail
seed="${KEKROP_INVOKER_SEED_REPO:-}"
if [ -z "$seed" ]; then
  echo "seed-invoker-repo: KEKROP_INVOKER_SEED_REPO not set, nothing to do"
  exit 0
fi
# The Maven settings want the Windows form /C:/dir; the shell wants C:/dir.
case "$seed" in /[A-Za-z]:/*) seed="${seed#/}" ;; esac
mkdir -p "$seed"
cd "$(dirname "$0")/.."
n=0
while IFS= read -r repo; do
  tar -C "$repo" --exclude=./org/kekrop --exclude='_remote.repositories' \
      --exclude='resolver-status.properties' --exclude='*.lastUpdated' --exclude='maven-metadata-*.xml*' -cf - . \
    | tar -C "$seed" --skip-old-files -xf -
  n=$((n + 1))
done < <(find . -type d -path '*/target/it-repo' -prune)
echo "seed-invoker-repo: merged $n sandbox repositories into $seed"
