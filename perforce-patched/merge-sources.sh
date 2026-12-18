#!/usr/bin/env bash
# Usage: merge-sources.sh <upstream branch, e.g. 263.9005> <out dir>
# Writes the patched files for another Rider build: a 3-way merge of our version, the upstream version on
# BASE_BRANCH (what the patch was written against) and the upstream version on the target branch.
# Fails on any conflict, or if upstream removed a file the patch touches.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
target="$1"
out="$2"
base="$(tr -d '[:space:]' < "$here/BASE_BRANCH")"
raw="https://raw.githubusercontent.com/JetBrains/intellij-plugins"
tmp="$(mktemp -d)"
mkdir -p "$out"

while read -r f; do
  [ -z "$f" ] && continue
  ours="$here/../PerforceIntegration/src/$f"
  mkdir -p "$out/$(dirname "$f")"
  if ! curl -fsSL "$raw/$base/PerforceIntegration/src/$f" -o "$tmp/base" 2>/dev/null; then
    # not upstream on the base branch: a file the patch adds
    cp "$ours" "$out/$f"
    echo "added   $f"
    continue
  fi
  if ! curl -fsSL "$raw/$target/PerforceIntegration/src/$f" -o "$tmp/theirs"; then
    echo "error: $f no longer exists upstream on $target" >&2
    exit 1
  fi
  if cmp -s "$tmp/base" "$tmp/theirs"; then
    cp "$ours" "$out/$f"
    echo "same    $f"
  else
    cp "$ours" "$tmp/merged"
    if ! git merge-file -L ours -L "$base" -L "$target" "$tmp/merged" "$tmp/base" "$tmp/theirs"; then
      echo "error: $f conflicts between the patch and upstream $target" >&2
      exit 1
    fi
    cp "$tmp/merged" "$out/$f"
    echo "merged  $f"
  fi
done < "$here/patched-files.txt"
