#!/usr/bin/env bash
# Deletes branches on GitHub, so nobody deletes them by hand (docs/DECISIONS.md, "Repository and workflow").
# Run by .github/workflows/branch-cleanup.yml with GH_TOKEN and GITHUB_REPOSITORY set; uses only `gh api`.
#
#   scripts/branch-cleanup.sh merged <branch> <head-sha>   a pull request from <branch> was merged: delete <branch>
#   scripts/branch-cleanup.sh all                          tidy up every branch
#
# Never deletes the default branch (main) or a branch that is the head or base of an open pull request. "merged" keeps
# the branch if it moved past the merged head. "all" deletes a branch whose head is the head of a merged pull request
# (its commits stay on the pull request's page); any other branch is unmerged work: it is first kept as the tag
# archive/<branch> at its head (an existing tag at the same commit is reused; one at another commit fails that
# branch, which is then kept), the tag is read back, and only then is the branch deleted. Just before a delete the
# branch's head is read again; if it moved, the branch is kept (a warning, not a failure).
# Every list is read in full before anything is done; if a list cannot be read, nothing is done and the script fails.
# With DRY_RUN=1 only reads, and prints what it would do. Exits 1 if any branch failed.
set -euo pipefail

REPO="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"
DRY_RUN="${DRY_RUN:-0}"
FAILED=0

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

# Returns 0 (and prints why) when branch $1 must be kept.
protected() {
  if [ "$1" = "main" ] || [ "$1" = "$DEFAULT_BRANCH" ]; then
    echo "$1: kept (default branch)"
    return 0
  fi
  if [ -n "${OPEN_PR[$1]:-}" ]; then
    echo "$1: kept (${OPEN_PR[$1]})"
    return 0
  fi
  return 1
}

case "${1:-}" in
  merged)
    BRANCH="${2:?branch name missing}"
    HEAD_SHA="${3:?head SHA missing}"
    if ! protected "$BRANCH"; then
      delete_branch "$BRANCH" "$HEAD_SHA"
    fi
    ;;
  all)
    # Head commit -> number of the merged pull request it was the head of. Can be empty (nothing merged yet); then
    # every branch is archived before it is deleted.
    MERGED_PRS=$(gh api --paginate "repos/$REPO/pulls?state=closed&per_page=100" \
      --jq '.[] | select(.merged_at != null) | [.number, .head.sha] | @tsv')
    declare -A MERGED_PR=()
    while IFS=$'\t' read -r number sha; do
      [ -n "$number" ] || continue
      MERGED_PR["$sha"]="$number"
    done <<< "$MERGED_PRS"
    BRANCHES=$(gh api --paginate "repos/$REPO/branches?per_page=100" --jq '.[] | [.name, .commit.sha] | @tsv')
    # The default branch always exists, so a list without it is not the real list.
    if ! cut -f 1 <<< "$BRANCHES" | grep -qxF -- "$DEFAULT_BRANCH"; then
      echo "::error::The branch list does not contain the default branch $DEFAULT_BRANCH; nothing was done" >&2
      exit 1
    fi
    while IFS=$'\t' read -r branch sha; do
      [ -n "$branch" ] || continue
      if protected "$branch"; then
        continue
      fi
      if [ -n "${MERGED_PR[$sha]:-}" ]; then
        echo "$branch: head of merged PR #${MERGED_PR[$sha]}"
        delete_branch "$branch" "$sha"
      else
        echo "$branch: unmerged work"
        archive_and_delete "$branch" "$sha"
      fi
    done <<< "$BRANCHES"
    ;;
  *)
    echo "Usage: scripts/branch-cleanup.sh merged <branch> <head-sha> | all" >&2
    exit 2
    ;;
esac

exit "$FAILED"
