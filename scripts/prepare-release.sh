#!/usr/bin/env bash
# Prepares a release (docs/DECISIONS.md, "Versions and releases"). Run from the repository root on the release PR's
# branch, then commit app/release.properties with the release notes:
#
#   scripts/prepare-release.sh 0.2.0
#
# After the PR is squash-merged, tag main's merge commit (not the branch) and push the tag; .github/workflows/release.yml
# fails for a tag whose commit is not on main:
#
#   git fetch origin main && git tag v0.2.0 origin/main && git push origin v0.2.0
#
# Sets versionCode in app/release.properties to exactly 1 more than the highest versionCode of all release tags (read
# from app/release.properties at each v<major>.<minor>.<patch> tag, fetched from origin first), whatever their version
# numbers, so running it twice does not raise it twice. The first release has no release tag and keeps versionCode 1.
# Fails if the version has leading zeros, the tag already exists or docs/release-notes/<version>.md is missing or
# empty; warns if the notes are still marked as a draft. release.yml checks the same rules again
# (scripts/check-release.sh).
set -euo pipefail

# v<major>.<minor>.<patch> without leading zeros, the same as scripts/check-release.sh.
RELEASE_TAG_PATTERN='^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$'

VERSION="${1:-}"
TAG="v$VERSION"
if [[ ! "$TAG" =~ $RELEASE_TAG_PATTERN ]]; then
  echo "Usage: scripts/prepare-release.sh <major>.<minor>.<patch> (numbers without leading zeros)" >&2
  exit 1
fi
PROPERTIES=app/release.properties

git fetch --quiet --tags origin || echo "Warning: could not fetch tags from origin; using the local tags" >&2
if git rev-parse --quiet --verify "refs/tags/$TAG" > /dev/null; then
  echo "Tag $TAG already exists" >&2
  exit 1
fi

NOTES="docs/release-notes/$VERSION.md"
if [ ! -f "$NOTES" ] || ! grep -q '[^[:space:]]' "$NOTES"; then
  echo "Release notes $NOTES are missing or empty" >&2
  exit 1
fi
# The same draft marker as scripts/check-release.sh.
if grep -m 1 '[^[:space:]]' "$NOTES" | grep -qiE '^[#>*_[:space:]]*draft[*_[:space:]]*($|—|–|-|:)'; then
  echo "Warning: $NOTES is still marked as a draft; the release fails until the draft line is removed" >&2
fi

version_code() {
  sed -n 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*\([0-9][0-9]*\)[[:space:]]*$/\1/p' | tail -n 1
}

CODE=$(version_code < "$PROPERTIES" || true)
if [ -z "$CODE" ]; then
  echo "$PROPERTIES has no numeric versionCode" >&2
  exit 1
fi
CODE=$((10#$CODE))

HIGHEST=0
HIGHEST_TAG=""
for OTHER in $(git tag --list 'v*.*.*' | grep -E "$RELEASE_TAG_PATTERN" || true); do
  OTHER_CODE=$(git show "$OTHER:$PROPERTIES" 2>/dev/null | version_code || true)
  if [ -z "$OTHER_CODE" ]; then
    echo "Release tag $OTHER has no versionCode in $PROPERTIES" >&2
    exit 1
  fi
  OTHER_CODE=$((10#$OTHER_CODE))
  if [ "$OTHER_CODE" -gt "$HIGHEST" ]; then
    HIGHEST=$OTHER_CODE
    HIGHEST_TAG=$OTHER
  fi
done

if [ -z "$HIGHEST_TAG" ]; then
  if [ "$CODE" -ne 1 ]; then
    echo "No release tag yet, so the first release needs versionCode 1, but $PROPERTIES has $CODE" >&2
    exit 1
  fi
  echo "No release tag yet: $VERSION is the first release and keeps versionCode 1"
  exit 0
fi

NEW=$((HIGHEST + 1))
if [ "$CODE" -eq "$NEW" ]; then
  echo "versionCode is already $NEW (highest release versionCode: $HIGHEST, $HIGHEST_TAG); nothing to change"
  exit 0
fi
if [ "$CODE" -gt "$NEW" ]; then
  echo "$PROPERTIES has versionCode $CODE, but the highest release versionCode is $HIGHEST ($HIGHEST_TAG); expected at most $NEW" >&2
  exit 1
fi
printf 'versionCode=%s\n' "$NEW" > "$PROPERTIES"
echo "versionCode raised from $CODE to $NEW for $VERSION (highest release versionCode: $HIGHEST, $HIGHEST_TAG); commit $PROPERTIES"
