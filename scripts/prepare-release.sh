#!/usr/bin/env bash
# Prepares a release (docs/DECISIONS.md, "Versions and releases"). Run from the repository root on the branch that
# will be merged before tagging, then commit app/release.properties:
#
#   scripts/prepare-release.sh 0.2.0
#
# Raises versionCode in app/release.properties by exactly 1 over the previous release tag (the highest
# v<major>.<minor>.<patch> tag, fetched from origin first), so running it twice does not raise it twice. The first
# release has no previous tag and keeps versionCode 1. Fails if the tag already exists or
# docs/release-notes/<version>.md is missing or empty; warns if the notes are still marked as a draft.
# .github/workflows/release.yml checks the same rules again (scripts/check-release.sh).
set -euo pipefail

VERSION="${1:-}"
if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Usage: scripts/prepare-release.sh <major>.<minor>.<patch>" >&2
  exit 1
fi
TAG="v$VERSION"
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
if grep -m 1 '[^[:space:]]' "$NOTES" | grep -qi '^[#>*_[:space:]]*draft'; then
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

PREVIOUS=$(git tag --list 'v*.*.*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1 || true)
if [ -z "$PREVIOUS" ]; then
  if [ "$CODE" -ne 1 ]; then
    echo "No previous release tag, so the first release needs versionCode 1, but $PROPERTIES has $CODE" >&2
    exit 1
  fi
  echo "No previous release tag: $VERSION is the first release and keeps versionCode 1"
  exit 0
fi

PREVIOUS_CODE=$(git show "$PREVIOUS:$PROPERTIES" 2>/dev/null | version_code || true)
if [ -z "$PREVIOUS_CODE" ]; then
  echo "Previous release tag $PREVIOUS has no versionCode in $PROPERTIES" >&2
  exit 1
fi
PREVIOUS_CODE=$((10#$PREVIOUS_CODE))
NEW=$((PREVIOUS_CODE + 1))
if [ "$CODE" -eq "$NEW" ]; then
  echo "versionCode is already $NEW (previous release $PREVIOUS has $PREVIOUS_CODE); nothing to change"
  exit 0
fi
if [ "$CODE" -ne "$PREVIOUS_CODE" ]; then
  echo "$PROPERTIES has versionCode $CODE, but the previous release $PREVIOUS has $PREVIOUS_CODE; expected $PREVIOUS_CODE or $NEW" >&2
  exit 1
fi
printf 'versionCode=%s\n' "$NEW" > "$PROPERTIES"
echo "versionCode raised from $PREVIOUS_CODE to $NEW for $VERSION (previous release: $PREVIOUS); commit $PROPERTIES"
