#!/usr/bin/env bash
# Deletes branches on GitHub, so nobody deletes them by hand (docs/DECISIONS.md, "Repository and workflow").
# Run by .github/workflows/branch-cleanup.yml with GH_TOKEN and GITHUB_REPOSITORY set; uses only `gh api` (and
# `git check-ref-format` to check names).
#
#   scripts/branch-cleanup.sh merged <branch> <head-sha>   a pull request from <branch> was merged: delete <branch>
#   scripts/branch-cleanup.sh named <delete> <archive>     tidy up only the named branches; <delete> and <archive> are
#                                                          lists separated by spaces or commas (one may be empty)
#
# Never deletes the default branch (main) or a branch that is the head or base of an open pull request. "merged" keeps
# the branch if it moved past the merged head. "named" looks at no other branch. It first checks every name (git
# ref-name rules; no wildcards, no leading "-" or "refs/"); if a name is invalid, both lists are empty or a branch is
# in both lists, nothing is done. A named branch that does not exist, is the default branch or belongs to an open pull
# request is skipped with a warning. A branch in <delete> is deleted only if its head is the head of a merged pull
# request (its commits stay on the pull request's page); otherwise it is kept and fails the run. A branch in <archive>
# is first kept as the tag archive/<branch> at its head (an existing tag at the same commit is reused; one at another
# commit fails that branch, which is then kept), the tag is read back, and only then is the branch deleted.
# Just before a delete the branch's head is read again; if it moved, the branch is kept (a warning, not a failure).
# Every list is read in full before anything is done; if a list cannot be read, nothing is done and the script fails.
# With DRY_RUN=1 only reads, and prints what it would do. Exits 1 if any branch failed.
set -euo pipefail

REPO="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"
DRY_RUN="${DRY_RUN:-0}"
FAILED=0

# For "named": the two lists of branch names, split on spaces and commas, all checked before anything is read from
# GitHub.
DELETE_NAMES=()
ARCHIVE_NAMES=()
if [ "${1:-}" = named ]; then
  if [ "$#" -gt 3 ]; then
    echo "Usage: scripts/branch-cleanup.sh named <delete> <archive>" >&2
    exit 2
  fi
  read -r -a DELETE_NAMES <<< "$(printf '%s' "${2:-}" | tr ',\t\n' '   ')"
  read -r -a ARCHIVE_NAMES <<< "$(printf '%s' "${3:-}" | tr ',\t\n' '   ')"
  if [ "${#DELETE_NAMES[@]}" -eq 0 ] && [ "${#ARCHIVE_NAMES[@]}" -eq 0 ]; then
    echo "::error::No branch named; nothing was done" >&2
    exit 1
  fi
  INVALID=0
  for name in "${DELETE_NAMES[@]}" "${ARCHIVE_NAMES[@]}"; do
    case "$name" in
      -* | refs/* | HEAD | @ | *[*?[]*)
        echo "::error::Not a branch name: $name" >&2
        INVALID=1
        continue
        ;;
    esac
    if ! git check-ref-format "refs/heads/$name"; then
      echo "::error::Not a branch name: $name" >&2
      INVALID=1
    fi
  done
  if [ "$INVALID" = 0 ]; then
    declare -A TO_DELETE=()
    for name in "${DELETE_NAMES[@]}"; do
      TO_DELETE["$name"]=1
    done
    for name in "${ARCHIVE_NAMES[@]}"; do
      if [ -n "${TO_DELETE[$name]:-}" ]; then
        echo "::error::$name is named under both delete and archive" >&2
        INVALID=1
      fi
    done
  fi
  if [ "$INVALID" = 1 ]; then
    echo "::error::Invalid branch lists; nothing was done" >&2
    exit 1
  fi
fi

# Percent-encodes each segment of a ref name for an API path, keeping the slashes.
encode() {
  jq -rn --arg s "$1" '$s | split("/") | map(@uri) | join("/")'
}

# Prints the commit a ref (e.g. heads/x, tags/y) points to, or nothing if the ref does not exist; fails on any other
# error.
ref_sha() {
  local out
  if out=$(gh api "repos/$REPO/git/ref/$(encode "$1")" --jq '.object.sha' 2>&1); then
    printf '%s\n' "$out"
  elif grep -q 'HTTP 404' <<< "$out"; then
    return 0
  else
    printf '%s\n' "$out" >&2
    return 1
  fi
}

fail() {
  echo "::error::$1"
  FAILED=1
}

warn() {
  echo "::warning::$1"
}

# Deletes branch $1 if its head is still $2.
delete_branch() {
  local branch="$1" expected="$2" current
  if ! current=$(ref_sha "heads/$branch"); then
    fail "$branch: could not read the branch; kept"
    return 0
  fi
  if [ -z "$current" ]; then
    echo "$branch: already deleted"
    return 0
  fi
  if [ "$current" != "$expected" ]; then
    warn "$branch: head moved from $expected to $current; kept"
    return 0
  fi
  if [ "$DRY_RUN" = 1 ]; then
    echo "$branch: WOULD DELETE (head $expected)"
    return 0
  fi
  if gh api -X DELETE "repos/$REPO/git/refs/heads/$(encode "$branch")" > /dev/null; then
    echo "$branch: deleted (head was $expected)"
  else
    fail "$branch: delete failed; kept"
  fi
}

# Keeps the head $2 of branch $1 as tag archive/$1, then deletes the branch.
archive_and_delete() {
  local branch="$1" sha="$2" tag="archive/$1" existing
  if ! existing=$(ref_sha "tags/$tag"); then
    fail "$branch: could not read tag $tag; kept"
    return 0
  fi
  if [ -n "$existing" ] && [ "$existing" != "$sha" ]; then
    fail "$branch: tag $tag already exists at $existing, not at the branch head $sha; kept"
    return 0
  fi
  if [ -n "$existing" ]; then
    echo "$branch: tag $tag already exists at $sha"
  elif [ "$DRY_RUN" = 1 ]; then
    echo "$branch: WOULD TAG $tag at $sha"
  else
    if ! gh api -X POST "repos/$REPO/git/refs" -f "ref=refs/tags/$tag" -f "sha=$sha" > /dev/null; then
      fail "$branch: could not create tag $tag; kept"
      return 0
    fi
    if ! existing=$(ref_sha "tags/$tag") || [ "$existing" != "$sha" ]; then
      fail "$branch: tag $tag does not read back as $sha; kept"
      return 0
    fi
    echo "$branch: tagged $tag at $sha"
  fi
  delete_branch "$branch" "$sha"
}

# Each list is read into a variable first, so `set -e` stops the script if `gh` fails (a `while … done < <(gh …)`
# loop would ignore that and carry on with a partial list).
DEFAULT_BRANCH=$(gh api "repos/$REPO" --jq '.default_branch')
if [ -z "$DEFAULT_BRANCH" ]; then
  echo "::error::Could not read the default branch" >&2
  exit 1
fi

# Branch names that are the head (from this repository) or base of an open pull request, with that PR's number.
# The list can be empty (no open pull request).
OPEN_PRS=$(gh api --paginate "repos/$REPO/pulls?state=open&per_page=100" \
  --jq '.[] | [.number, .head.ref, (.head.repo.full_name // ""), .base.ref] | @tsv')
declare -A OPEN_PR=()
while IFS=$'\t' read -r number head head_repo base; do
  [ -n "$number" ] || continue
  if [ "$head_repo" = "$REPO" ]; then
    OPEN_PR["$head"]="head of open PR #$number"
  fi
  OPEN_PR["$base"]="base of open PR #$number"
done <<< "$OPEN_PRS"

# Returns 0 when branch $1 must be kept, with the reason in KEPT_WHY.
protected() {
  if [ "$1" = "main" ] || [ "$1" = "$DEFAULT_BRANCH" ]; then
    KEPT_WHY="default branch"
    return 0
  fi
  if [ -n "${OPEN_PR[$1]:-}" ]; then
    KEPT_WHY="${OPEN_PR[$1]}"
    return 0
  fi
  return 1
}

# For "named": sets NAMED_SHA to the head of branch $1, or to nothing (with a warning, or a failure if the branch could
# not be read) when the branch is skipped. Each branch is handled once, even if named twice.
declare -A SEEN=()
named_head() {
  NAMED_SHA=""
  if [ -n "${SEEN[$1]:-}" ]; then
    return 0
  fi
  SEEN["$1"]=1
  if protected "$1"; then
    warn "$1: kept ($KEPT_WHY)"
    return 0
  fi
  local sha
  if ! sha=$(ref_sha "heads/$1"); then
    fail "$1: could not read the branch; kept"
    return 0
  fi
  if [ -z "$sha" ]; then
    warn "$1: no such branch; skipped"
    return 0
  fi
  NAMED_SHA="$sha"
}

case "${1:-}" in
  merged)
    BRANCH="${2:?branch name missing}"
    HEAD_SHA="${3:?head SHA missing}"
    if protected "$BRANCH"; then
      echo "$BRANCH: kept ($KEPT_WHY)"
    else
      delete_branch "$BRANCH" "$HEAD_SHA"
    fi
    ;;
  named)
    # Head commit -> number of the merged pull request it was the head of. Can be empty (nothing merged yet).
    MERGED_PRS=$(gh api --paginate "repos/$REPO/pulls?state=closed&per_page=100" \
      --jq '.[] | select(.merged_at != null) | [.number, .head.sha] | @tsv')
    declare -A MERGED_PR=()
    while IFS=$'\t' read -r number sha; do
      [ -n "$number" ] || continue
      MERGED_PR["$sha"]="$number"
    done <<< "$MERGED_PRS"
    for branch in "${DELETE_NAMES[@]}"; do
      named_head "$branch"
      [ -n "$NAMED_SHA" ] || continue
      if [ -n "${MERGED_PR[$NAMED_SHA]:-}" ]; then
        echo "$branch: head of merged PR #${MERGED_PR[$NAMED_SHA]}"
        delete_branch "$branch" "$NAMED_SHA"
      else
        fail "$branch: not merged (head $NAMED_SHA is not the head of a merged pull request); kept; name it under archive"
      fi
    done
    for branch in "${ARCHIVE_NAMES[@]}"; do
      named_head "$branch"
      [ -n "$NAMED_SHA" ] || continue
      echo "$branch: to archive"
      archive_and_delete "$branch" "$NAMED_SHA"
    done
    ;;
  *)
    echo "Usage: scripts/branch-cleanup.sh merged <branch> <head-sha> | named <delete> <archive>" >&2
    exit 2
    ;;
esac

exit "$FAILED"
