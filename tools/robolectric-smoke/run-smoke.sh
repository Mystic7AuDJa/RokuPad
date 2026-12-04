#!/usr/bin/env bash
# Runs the Robolectric screen smoke test. Needs build-apk.sh to have run first.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../.." && pwd)"
WORK="${WORK:-$ROOT/build-out/work}"
JAR="$(ls "$ROOT/tools/container-build/build/libs/"*.jar | head -1)"
cd "$HERE" && "${GRADLE:-gradle}" --console=plain -Pwork="$WORK" -PappJar="$JAR" -PandroidJar="${COMPILE_JAR:-$HOME/.cache/rokupad-build/android-all-16-robolectric-13921718-2.jar}" test "$@"
