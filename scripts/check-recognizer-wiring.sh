#!/usr/bin/env bash
# Checks where an APK's text recognition model comes from (docs/plans/step-5-background-ocr.md):
#
#   scripts/check-recognizer-wiring.sh standard <apk>
#   scripts/check-recognizer-wiring.sh noGooglePlay <apk>
#
# The build without Google Play services must contain the bundled recognizer: the class that selects the bundled model
# (ModuleDescriptor), its creator (BundledTextRecognizerCreator), the native pipeline for arm64-v8a, the model files,
# and no native code for any other ABI. The standard build must contain none of it (it uses Google Play services'
# shared model). Class names come from the APK's dex files (dexdump), file names from its file list.
# Needs DEXDUMP (the path of build-tools/<version>/dexdump) and unzip. Exits 1 with ::error:: lines when a check fails.
set -euo pipefail

BUILD="${1:?usage: check-recognizer-wiring.sh standard|noGooglePlay <apk>}"
APK="${2:?usage: check-recognizer-wiring.sh standard|noGooglePlay <apk>}"
DEXDUMP="${DEXDUMP:?set DEXDUMP to the dexdump of build-tools}"

BUNDLED_CLASSES=(
  "Lcom/google/android/gms/dynamite/descriptors/com/google/mlkit/dynamite/text/latin/ModuleDescriptor;"
  "Lcom/google/mlkit/vision/text/bundled/common/BundledTextRecognizerCreator;"
)
PIPELINE="lib/arm64-v8a/libmlkit_google_ocr_pipeline.so"
MODELS="assets/mlkit-google-ocr-models/"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

unzip -Z1 "$APK" > "$WORK/files.txt"
[ -s "$WORK/files.txt" ] || { echo "::error::$APK: empty file list"; exit 1; }
unzip -q "$APK" 'classes*.dex' -d "$WORK/dex"
for DEX in "$WORK"/dex/classes*.dex; do
  "$DEXDUMP" "$DEX" | sed -nE "s/^  Class descriptor  : '(.*)'$/\1/p"
done > "$WORK/classes.txt"
[ -s "$WORK/classes.txt" ] || { echo "::error::$APK: no classes found in its dex files"; exit 1; }

FAIL=0
has_class() { grep -qxF "$1" "$WORK/classes.txt"; }
has_file() { grep -qxF "$1" "$WORK/files.txt"; }
has_models() { grep -q "^${MODELS}." "$WORK/files.txt"; }

case "$BUILD" in
  noGooglePlay)
    for CLASS in "${BUNDLED_CLASSES[@]}"; do
      has_class "$CLASS" || { echo "::error::$APK lacks class $CLASS"; FAIL=1; }
    done
    has_file "$PIPELINE" || { echo "::error::$APK lacks $PIPELINE"; FAIL=1; }
    has_models || { echo "::error::$APK lacks the model files in $MODELS"; FAIL=1; }
    OTHER_ABIS=$(grep -E '^lib/' "$WORK/files.txt" | cut -d / -f 2 | sort -u | grep -vxF arm64-v8a || true)
    if [ -n "$OTHER_ABIS" ]; then
      echo "::error::$APK contains native code for other ABIs: $(echo "$OTHER_ABIS" | paste -sd ' ' -)"
      FAIL=1
    fi
    ;;
  standard)
    for CLASS in "${BUNDLED_CLASSES[@]}"; do
      if has_class "$CLASS"; then echo "::error::$APK contains class $CLASS"; FAIL=1; fi
    done
    if grep -q '/libmlkit_google_ocr_pipeline\.so$' "$WORK/files.txt"; then
      echo "::error::$APK contains the bundled recognizer's native pipeline"
      FAIL=1
    fi
    if has_models; then echo "::error::$APK contains the bundled model files ($MODELS)"; FAIL=1; fi
    ;;
  *)
    echo "::error::Unknown build '$BUILD' (standard or noGooglePlay)"
    exit 1
    ;;
esac

[ "$FAIL" -eq 0 ] && echo "$APK: text recognition wiring is right for the $BUILD build"
exit "$FAIL"
