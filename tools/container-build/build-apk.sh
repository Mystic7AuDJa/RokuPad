#!/usr/bin/env bash
# Builds a signed RokuPad APK without the Android SDK, using
# Ubuntu's packaged Android tools. This is how the APK in the zip was built
# (the official SDK download server was not reachable from the build machine).
# Android Studio users: ignore this and use the normal Gradle project at the root.
#
# Needs (Ubuntu 24.04): sudo apt install aapt android-sdk-build-tools dalvik-exchange \
#        apksigner zipalign dexdump openjdk-17-jdk-headless python3 curl zip unzip
#        plus Gradle 8.x on PATH (or GRADLE=/path/to/gradle).
# Usage: tools/container-build/build-apk.sh [output.apk]
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT_APK="${1:-$ROOT/build-out/RokuPad.apk}"
WORK="${WORK:-$ROOT/build-out/work}"
CACHE="${CACHE:-$HOME/.cache/rokupad-build}"
GRADLE="${GRADLE:-gradle}"
AAPT2="${AAPT2:-$(command -v aapt2 || echo /usr/lib/android-sdk/build-tools/debian/aapt2)}"
DX="${DX:-$(command -v dx || command -v dalvik-exchange || echo /usr/lib/android-sdk/build-tools/debian/dx)}"
VERSION_NAME="$(sed -n 's/.*VERSION_NAME = "\(.*\)".*/\1/p' "$ROOT/app/src/main/java/app/rokupad/BuildInfo.kt")"
VERSION_CODE="$(sed -n 's/.*VERSION_CODE = \([0-9]*\).*/\1/p' "$ROOT/app/src/main/java/app/rokupad/BuildInfo.kt")"
MAVEN="${MAVEN:-https://repo.maven.apache.org/maven2}"

# Robolectric's android-all jars are full Android framework jars published on
# Maven Central. API 36 is the compile classpath; aapt2 from Ubuntu links
# resources against the API 33 table because it cannot read the API 36 one.
COMPILE_V="16-robolectric-13921718-2"
RES_V="13-robolectric-9030017"
mkdir -p "$CACHE" "$WORK"
fetch() { # version
  local f="$CACHE/android-all-$1.jar"
  if [ ! -s "$f" ]; then
    echo "Downloading android-all $1 ..." >&2
    curl -fsSL --retry 5 --retry-all-errors -o "$f.part" "$MAVEN/org/robolectric/android-all/$1/android-all-$1.jar"
    mv "$f.part" "$f"
  fi
  echo "$f"
}
COMPILE_JAR="${COMPILE_JAR:-$(fetch $COMPILE_V)}"
RES_JAR="${RES_JAR:-$(fetch $RES_V)}"

echo "== 1/7 resources (aapt2) =="
rm -rf "$WORK"; mkdir -p "$WORK/gen" "$WORK/dex"
# The manifest has no package attribute (Android Studio style); add it for aapt2.
sed 's#<manifest #<manifest package="app.rokupad" #' "$ROOT/app/src/main/AndroidManifest.xml" > "$WORK/AndroidManifest.xml"
"$AAPT2" compile --dir "$ROOT/app/src/main/res" -o "$WORK/res.zip"
"$AAPT2" link -o "$WORK/base.apk" -I "$RES_JAR" --manifest "$WORK/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 36 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$WORK/gen" --auto-add-overlay "$WORK/res.zip"

echo "== 2/7 compile + unit tests (Kotlin 2.0.21, JUnit) =="
TEST_TASK=test; [ "${SKIP_TESTS:-0}" = "1" ] && TEST_TASK=""
( cd "$HERE" && "$GRADLE" -q --console=plain -PandroidJar="$COMPILE_JAR" -PgenDir="$WORK/gen" clean jar runtimeJars $TEST_TASK )

echo "== 3/7 dex (dx, min API 26) =="
mkdir -p "$WORK/dexin"
( cd "$WORK/dexin" && unzip -qo "$HERE/build/libs/"*.jar )
for j in "$HERE/build/runtime-jars/"*.jar; do ( cd "$WORK/dexin" && unzip -qo "$j" -x 'META-INF/*' ); done
rm -rf "$WORK/dexin/META-INF"
"$DX" --dex --min-sdk-version=26 --output="$WORK/dex/classes.dex" "$WORK/dexin"

echo "== 4/7 guard: no invokedynamic reachable from app code =="
"${DEXDUMP:-$(command -v dexdump || echo /usr/lib/android-sdk/build-tools/debian/dexdump)}" -d "$WORK/dex/classes.dex" > "$WORK/dexdump.txt"
APP_BAD=$(awk '/Class descriptor/ {app = ($0 ~ /Lapp\/rokupad\//)} app && /invoke-(custom|polymorphic)/' "$WORK/dexdump.txt" | wc -l)
# Kotlin stdlib methods that still contain invokedynamic after dx; app code must not call them.
FORBIDDEN='Lkotlin/comparisons/ComparisonsKt__ComparisonsKt;\.(compareBy|nullsFirst|nullsLast|then|thenDescending)|Lkotlin/streams/jdk8/|Lkotlin/uuid/'
APP_CALLS=$(awk '/Class descriptor/ {app = ($0 ~ /Lapp\/rokupad\//)} app' "$WORK/dexdump.txt" | grep -Ec "$FORBIDDEN" || true)
if [ "$APP_BAD" != "0" ] || [ "$APP_CALLS" != "0" ]; then
  echo "FAIL: app code uses invokedynamic ($APP_BAD) or forbidden stdlib calls ($APP_CALLS)"; exit 1
fi
echo "ok"

echo "== 5/7 package =="
cp "$WORK/base.apk" "$WORK/unsigned.apk"
( cd "$WORK/dex" && zip -q -X "$WORK/unsigned.apk" classes.dex )
zipalign -f -p 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

echo "== 6/7 sign =="
PROPS="$ROOT/signing/keystore.properties"
KS_DIR="$ROOT/signing"
if [ ! -f "$PROPS" ]; then
  # No release key: sign with a throwaway key so the APK still installs on a
  # clean phone. It can't update a release-signed install.
  KS_DIR="$ROOT/build-out/throwaway-key"
  PROPS="$KS_DIR/keystore.properties"
  if [ ! -f "$PROPS" ]; then
    mkdir -p "$KS_DIR"
    keytool -genkeypair -keystore "$KS_DIR/throwaway.p12" -storetype PKCS12 -alias rokupad \
      -keyalg RSA -keysize 2048 -validity 3650 -storepass rokupad -keypass rokupad \
      -dname "CN=RokuPad local build" >/dev/null
    printf 'storeFile=throwaway.p12\nstorePassword=rokupad\nkeyAlias=rokupad\nkeyPassword=rokupad\n' > "$PROPS"
  fi
  echo "WARNING: signing/keystore.properties not found, signing with a throwaway key."
  echo "         This APK will not install over a release build (see signing/README-SIGNING.txt)."
fi
prop() { sed -n "s/^$1=//p" "$PROPS" | tr -d '\r'; }
mkdir -p "$(dirname "$OUT_APK")"
apksigner sign --ks "$KS_DIR/$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" \
  --ks-pass "pass:$(prop storePassword)" --key-pass "pass:$(prop keyPassword)" \
  --min-sdk-version 26 --out "$OUT_APK" "$WORK/aligned.apk"

echo "== 7/7 verify =="
apksigner verify --verbose --print-certs "$OUT_APK" | grep -E "Verified|Number of signers|certificate SHA-256" || true
zipalign -c -p 4 "$OUT_APK" && echo "zipalign ok"
aapt dump badging "$OUT_APK" | grep -E "^package|sdkVersion|targetSdkVersion|launchable" || true
echo "Built $OUT_APK"
