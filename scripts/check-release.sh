#!/usr/bin/env bash
# Checks that a release tag can be released (docs/DECISIONS.md, "Versions and releases").
# Run by .github/workflows/release.yml before the build; can also be run locally from the repository root.
#
#   scripts/check-release.sh v0.1.0
#
# Fails unless:
#   - the tag is v<major>.<minor>.<patch>;
#   - docs/release-notes/<version>.md exists, is not empty, and is no longer marked as a draft;
#   - versionCode in app/release.properties is exactly 1 higher than at the previous release tag (the highest other
#     v<major>.<minor>.<patch> tag in this clone), or 1 when there is no previous release tag.
# The previous tags must be in the clone (release.yml checks out with full history and tags).
# Prints version=<version> and version-code=<versionCode>, also to $GITHUB_OUTPUT when set.
set -euo pipefail

TAG="${1:-}"
if [[ ! "$TAG" =~ ^v([0-9]+\.[0-9]+\.[0-9]+)$ ]]; then
  echo "::error::Release tag '$TAG' is not v<major>.<minor>.<patch>" >&2
  exit 1
fi
VERSION="${BASH_REMATCH[1]}"
FAIL=0

NOTES="docs/release-notes/$VERSION.md"
if [ ! -f "$NOTES" ] || ! grep -q '[^[:space:]]' "$NOTES"; then
  echo "::error::Release notes $NOTES are missing or empty" >&2
  FAIL=1
elif grep -m 1 '[^[:space:]]' "$NOTES" | grep -qi '^[#>*_[:space:]]*draft'; then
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

PREVIOUS=$(git tag --list 'v*.*.*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | grep -vxF "$TAG" | sort -V | tail -n 1 || true)
if [ -z "$PREVIOUS" ]; then
  EXPECTED=1
  echo "No previous release tag: the first release has versionCode 1"
else
  PREVIOUS_CODE=$(git show "$PREVIOUS:app/release.properties" 2>/dev/null | version_code || true)
  if [ -z "$PREVIOUS_CODE" ]; then
    echo "::error::Previous release tag $PREVIOUS has no versionCode in app/release.properties" >&2
    exit 1
  fi
  EXPECTED=$((10#$PREVIOUS_CODE + 1))
  echo "Previous release tag: $PREVIOUS (versionCode $PREVIOUS_CODE)"
fi
if [ "$CODE" -ne "$EXPECTED" ]; then
  echo "::error::versionCode in app/release.properties is $CODE, expected $EXPECTED (run scripts/prepare-release.sh $VERSION before tagging)" >&2
  FAIL=1
fi

if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
echo "version=$VERSION"
echo "version-code=$CODE"
if [ -n "${GITHUB_OUTPUT:-}" ]; then
  echo "version=$VERSION" >> "$GITHUB_OUTPUT"
  echo "version-code=$CODE" >> "$GITHUB_OUTPUT"
fi
