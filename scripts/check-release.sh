#!/usr/bin/env bash
# Checks that a version can be released (docs/DECISIONS.md, "Versions and releases").
# Run by .github/workflows/release.yml before the build, with the tag it is about to create; can also be run locally
# from the repository root on an up-to-date main:
#
#   scripts/check-release.sh v0.1.0
#
# Fails unless:
#   - the tag is v<major>.<minor>.<patch>, each number without leading zeros;
#   - the tag does not exist yet (release.yml creates it only after every check passed);
#   - the commit to be tagged ($RELEASE_COMMIT, default HEAD) is the head of main ($RELEASE_MAIN_REF, default
#     origin/main): a release is made from main's merge commit after its PR is squash-merged. In CI this is always
#     true (the checkout sets origin/main to the dispatched commit); there release.yml's GitHub API check enforces it;
#   - docs/release-notes/<version>.md exists, is not empty, and its first line is not a draft marker ("Draft" alone,
#     or "Draft" followed by a dash or colon, such as "Draft — not approved");
#   - versionCode in app/release.properties is exactly 1 higher than the highest versionCode of all existing release
#     tags (read from app/release.properties at each tag), or 1 when there is no release tag yet.
# Release tags and main must be in the clone (release.yml checks out with full history, all branches and tags).
# Prints version=<version>, version-code=<versionCode> and commit=<full SHA>, also to $GITHUB_OUTPUT when set.
set -euo pipefail

# v<major>.<minor>.<patch> without leading zeros (v0.10.0, not v0.010.0 or v01.2.3).
RELEASE_TAG_PATTERN='^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$'

TAG="${1:-}"
if [[ ! "$TAG" =~ $RELEASE_TAG_PATTERN ]]; then
  echo "::error::Release tag '$TAG' is not v<major>.<minor>.<patch> (numbers without leading zeros)" >&2
  exit 1
fi
VERSION="${TAG#v}"
FAIL=0

if git rev-parse --quiet --verify "refs/tags/$TAG" > /dev/null; then
  echo "::error::Tag $TAG already exists; a version is released only once" >&2
  FAIL=1
fi

COMMIT="${RELEASE_COMMIT:-HEAD}"
MAIN_REF="${RELEASE_MAIN_REF:-origin/main}"
if ! git rev-parse --quiet --verify "$MAIN_REF^{commit}" > /dev/null; then
  echo "::error::$MAIN_REF is not in this clone, so the commit cannot be checked against main" >&2
  exit 1
fi
COMMIT_SHA=$(git rev-parse --verify "$COMMIT^{commit}")
MAIN_SHA=$(git rev-parse --verify "$MAIN_REF^{commit}")
if [ "$COMMIT_SHA" != "$MAIN_SHA" ]; then
  echo "::error::The commit $COMMIT_SHA is not the head of main ($MAIN_SHA); release from main right after the release PR is squash-merged" >&2
  FAIL=1
fi

# True when the first non-blank line of the file is a draft marker: "Draft" alone or followed by a dash or colon,
# ignoring Markdown heading, quote and emphasis marks ("# Draft", "**Draft — not approved**"); "Drafting …" is not.
is_draft() {
  grep -m 1 '[^[:space:]]' "$1" \
    | grep -qiE '^[#>*_[:space:]]*draft[*_[:space:]]*($|—|–|-|:)'
}

NOTES="docs/release-notes/$VERSION.md"
if [ ! -f "$NOTES" ] || ! grep -q '[^[:space:]]' "$NOTES"; then
  echo "::error::Release notes $NOTES are missing or empty" >&2
  FAIL=1
elif is_draft "$NOTES"; then
  echo "::error::Release notes $NOTES are still marked as a draft; remove the draft line once the owner has approved them" >&2
  FAIL=1
fi

# Reads versionCode from release.properties text on stdin.
version_code() {
  sed -n 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*\([0-9][0-9]*\)[[:space:]]*$/\1/p' | tail -n 1
}

CODE=$(version_code < app/release.properties || true)
if [ -z "$CODE" ]; then
  echo "::error::app/release.properties has no numeric versionCode" >&2
  exit 1
fi
CODE=$((10#$CODE))

# The highest versionCode of every release tag, whatever its version number: a fix release on an older line can carry
# a higher versionCode than a later version.
HIGHEST=0
HIGHEST_TAG=""
for OTHER in $(git tag --list 'v*.*.*' | grep -E "$RELEASE_TAG_PATTERN" || true); do
  OTHER_CODE=$(git show "$OTHER:app/release.properties" 2>/dev/null | version_code || true)
  if [ -z "$OTHER_CODE" ]; then
    echo "::error::Release tag $OTHER has no versionCode in app/release.properties" >&2
    exit 1
  fi
  OTHER_CODE=$((10#$OTHER_CODE))
  if [ "$OTHER_CODE" -gt "$HIGHEST" ]; then
    HIGHEST=$OTHER_CODE
    HIGHEST_TAG=$OTHER
  fi
done
EXPECTED=$((HIGHEST + 1))
if [ -z "$HIGHEST_TAG" ]; then
  echo "No release tag yet: the first release has versionCode 1"
else
  echo "Highest versionCode of the release tags: $HIGHEST ($HIGHEST_TAG)"
fi
if [ "$CODE" -ne "$EXPECTED" ]; then
  echo "::error::versionCode in app/release.properties is $CODE, expected $EXPECTED (run scripts/prepare-release.sh $VERSION in the release PR)" >&2
  FAIL=1
fi

if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
OUTPUT=$(printf 'version=%s\nversion-code=%s\ncommit=%s\n' "$VERSION" "$CODE" "$COMMIT_SHA")
echo "$OUTPUT"
if [ -n "${GITHUB_OUTPUT:-}" ]; then
  echo "$OUTPUT" >> "$GITHUB_OUTPUT"
fi
