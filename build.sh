#!/usr/bin/env bash
# Builds and signs Shield Home with pinned Maven libraries and R8 shrinking.
#
# SHARED SCRIPT: runs unchanged in Grok's Linux sandbox AND on Windows (Git Bash).
# Keep it portable: no hardcoded /workspace paths, no `zip`, call SDK tools via `tool`.
#
# Usage: bash build.sh [--install]      (--install: adb install -r to the Shield)
#        bash build.sh --aab            (also builds a signed Play-ready App Bundle, see below)
#        bash build.sh --dev            (dev copy: package com.signatureapps.signaturetv.dev, label "Signature TV Dev",
#                                        unlock always owned, output shieldhome-dev.apk; installs alongside the release)
#
# Settings (all optional; defaults work in both environments):
#   ANDROID_SDK               SDK root                     (default: ~/android-sdk)
#   JAVA_HOME                 JDK used for javac/jar        (default: PATH, else ~/jdk-17)
#   SHIELDHOME_KEYSTORE       signing keystore              (default: shieldhome/key.jks, else ~/keys/shieldhome/key.jks)
#   SHIELDHOME_KEYSTORE_PASS  keystore password             (default: keystore-password.txt next to the keystore)
#   SHIELD_ADDR               adb address for --install     (default: 192.168.0.155:5555)
#
# App Bundle (--aab):
#   SHIELDHOME_AAB            output bundle                 (default: ../signature-tv-<versionName>.aab next to the repo)
#   BUNDLETOOL_JAR            bundletool jar                (default: ../tools/bundletool-all-<BUNDLETOOL_VERSION>.jar,
#                                                            downloaded from GitHub if missing, SHA-256 checked)
#   Links resources in proto format, arranges the manifest, resources and dex in base-module layout,
#   builds the bundle with bundletool, signs it with the same keystore (alias k), then validates it and
#   converts it to a universal APK set to confirm it produces an installable APK. Nothing is uploaded.
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$REPO/shieldhome"
OUT_APK="$REPO/shieldhome.apk"
DEV_OUT_APK="$REPO/shieldhome-dev.apk"
DEV_PACKAGE=com.signatureapps.signaturetv.dev
DEV_LABEL="Signature TV Dev"
RELEASE_LABEL="Signature TV"
SDK="${ANDROID_SDK:-$HOME/android-sdk}"
B="$SDK/build-tools/36.0.0"
P="$SDK/platforms/android-36/android.jar"

die() { echo "ERROR: $*" >&2; exit 1; }

sha256() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1
  else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

AAB=0; INSTALL=0; DEV=0
for arg in "$@"; do
  case "$arg" in
    --aab) AAB=1 ;;
    --install) INSTALL=1 ;;
    --dev) DEV=1 ;;
    *) die "unknown option $arg (use --install, --aab or --dev)" ;;
  esac
done
[ "$DEV" = 0 ] || [ "$AAB" = 0 ] || die "--dev cannot be combined with --aab"
MANIFEST=AndroidManifest.xml
DEV_ARGS=()
if [ "$DEV" = 1 ]; then
  OUT_APK="$DEV_OUT_APK"
  DEV_ARGS=(--rename-manifest-package "$DEV_PACKAGE")
fi

# SDK tools are .exe/.bat on Windows and plain binaries on Linux.
tool() {
  local name="$1"; shift
  for candidate in "$B/$name" "$B/$name.exe" "$B/$name.bat"; do
    if [ -f "$candidate" ]; then "$candidate" "$@"; return; fi
  done
  die "$name not found in $B"
}

# JDK: honour JAVA_HOME, else PATH, else the Windows install at ~/jdk-17.
if [ -n "${JAVA_HOME:-}" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
elif ! command -v javac >/dev/null 2>&1 && [ -d "$HOME/jdk-17" ]; then
  export JAVA_HOME="$HOME/jdk-17"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
command -v javac >/dev/null 2>&1 || die "javac not found (set JAVA_HOME)"
[ -f "$P" ] || die "android.jar not found at $P (set ANDROID_SDK)"

# Keystore + password.
KS="${SHIELDHOME_KEYSTORE:-}"
if [ -z "$KS" ]; then
  if [ -f "$SRC/key.jks" ]; then KS="$SRC/key.jks"; else KS="$HOME/keys/shieldhome/key.jks"; fi
fi
[ -f "$KS" ] || die "keystore not found at $KS (set SHIELDHOME_KEYSTORE)"
if [ -z "${SHIELDHOME_KEYSTORE_PASS:-}" ]; then
  PASS_FILE="$(dirname "$KS")/keystore-password.txt"
  [ -f "$PASS_FILE" ] || die "SHIELDHOME_KEYSTORE_PASS is not set and $PASS_FILE does not exist"
  SHIELDHOME_KEYSTORE_PASS="$(tr -d '\r\n' < "$PASS_FILE")"
fi
export SHIELDHOME_KEYSTORE_PASS

cd "$SRC"
rm -rf out && mkdir -p out/cls out/dex out/lib out/genflags
# Build-time unlock flag: Unlock treats the paid unlock as owned only when DEV is true (dev builds).
DEV_FLAG=false; [ "$DEV" = 0 ] || DEV_FLAG=true
# Variant sources: src-dev/ (dev-only features such as the Pluto Live TV row) or src-release/ (empty stand-ins), so dev code never ships to Play.
VARIANT_SRC=src-release; [ "$DEV" = 0 ] || VARIANT_SRC=src-dev
printf 'package com.chris.shieldhome;\nfinal class BuildFlags { static final boolean DEV=%s; }\n' "$DEV_FLAG" > out/genflags/BuildFlags.java
if [ "$DEV" = 1 ]; then
  MANIFEST=out/AndroidManifest.xml
  sed "s/android:label=\"$RELEASE_LABEL\"/android:label=\"$DEV_LABEL\"/" AndroidManifest.xml > "$MANIFEST"
  grep -q "android:label=\"$DEV_LABEL\"" "$MANIFEST" || die "could not set the dev app label"
fi

# Resolve pinned Maven artifacts, then unpack AARs and collect compile/resource inputs.
LIB_JARS=(); LIB_RES_ARGS=(); EXTRA_PACKAGES=(); R8_RULES=()
M2="$REPO/../tools/m2"
while read -r coordinate digest; do
  digest="${digest%$'\r'}"; coordinate="${coordinate%$'\r'}"  # tolerate CRLF checkouts (git autocrlf on Windows)
  case "$coordinate" in ''|\#*) continue ;; esac
  IFS=: read -r group artifact version ext <<< "$coordinate"
  file="$artifact-$version.$ext"
  artifact_file="$M2/$file"
  if [ ! -f "$artifact_file" ]; then
    mkdir -p "$M2"
    path="${group//.//}/$artifact/$version/$file"
    curl -fsSL -o "$artifact_file.part" "https://dl.google.com/android/maven2/$path" || \
      curl -fsSL -o "$artifact_file.part" "https://repo1.maven.org/maven2/$path" || die "download failed: $coordinate"
    mv "$artifact_file.part" "$artifact_file"
  fi
  [ "$(sha256 "$artifact_file")" = "$digest" ] || die "SHA-256 mismatch: $coordinate"
  if [ "$ext" = jar ]; then
    LIB_JARS+=("$artifact_file")
  else
    libdir="out/lib/$artifact"
    mkdir -p "$libdir"
    (cd "$libdir" && jar xf "$artifact_file")
    [ ! -f "$libdir/classes.jar" ] || LIB_JARS+=("$SRC/$libdir/classes.jar")
    if [ -d "$libdir/libs" ]; then
      for jarfile in "$libdir"/libs/*.jar; do [ -f "$jarfile" ] && LIB_JARS+=("$SRC/$jarfile"); done
    fi
    [ ! -f "$libdir/proguard.txt" ] || R8_RULES+=("$SRC/$libdir/proguard.txt")
    if [ -d "$libdir/res" ] && [ -n "$(find "$libdir/res" -type f -print -quit)" ]; then
      tool aapt2 compile --dir "$libdir/res" -o "out/lib/$artifact.zip"
      LIB_RES_ARGS+=("-R" "out/lib/$artifact.zip")
      package="$(sed -nE 's/.*package="([^"]+)".*/\1/p' "$libdir/AndroidManifest.xml" | head -1)"
      [ -z "$package" ] || EXTRA_PACKAGES+=("$package")
    fi
  fi
done < libs.txt

tool aapt2 compile --dir res -o out/res.zip
# Share this exact library-resource argument list between APK and bundle links.
LINK_LIB_ARGS=("${LIB_RES_ARGS[@]}")
EXTRA_ARGS=(); [ ${#EXTRA_PACKAGES[@]} -eq 0 ] || EXTRA_ARGS=(--extra-packages "$(IFS=:; echo "${EXTRA_PACKAGES[*]}")")
tool aapt2 link -o out/base.apk -I "$P" --manifest "$MANIFEST" out/res.zip "${LINK_LIB_ARGS[@]}" --auto-add-overlay --java out/gen --custom-package com.chris.shieldhome "${EXTRA_ARGS[@]}" "${DEV_ARGS[@]}" --proguard out/aapt-rules.txt

# Compile; hide javac's obsolete-target noise but still fail on real errors.
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) CP_SEP=';' ;; *) CP_SEP=':' ;; esac
winpath() { if [ "$CP_SEP" = ';' ] && command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else printf '%s' "$1"; fi; }  # Windows javac needs C:\ paths in a ;-list
CP="$(winpath "$P")"; for libjar in "${LIB_JARS[@]}"; do CP="$CP$CP_SEP$(winpath "$libjar")"; done
if ! javac -encoding UTF-8 -g:none -source 8 -target 8 -nowarn -cp "$CP" -d out/cls $(find src "$VARIANT_SRC" out/gen out/genflags -name '*.java') > out/javac.log 2>&1; then
  cat out/javac.log >&2
  die "javac failed"
fi
grep -v -i -e warn -e Note out/javac.log || true

(cd out/cls && jar cf ../c.jar .)
R8_ARGS=(--release --min-api 26 --lib "$P" --output out/dex --pg-conf proguard-rules.pro --pg-conf out/aapt-rules.txt)
for rule in "${R8_RULES[@]}"; do R8_ARGS+=(--pg-conf "$rule"); done
java -cp "$B/lib/d8.jar" com.android.tools.r8.R8 "${R8_ARGS[@]}" out/c.jar "${LIB_JARS[@]}"

# Add classes.dex with aapt (ships in build-tools on every OS; replaces `zip`).
cp out/base.apk out/u.apk
(cd out/dex && tool aapt add ../u.apk classes.dex >/dev/null)
tool zipalign -f 4 out/u.apk out/a.apk
tool apksigner sign --ks "$KS" --ks-pass env:SHIELDHOME_KEYSTORE_PASS --out "$OUT_APK" out/a.apk
ls -la "$OUT_APK"

if [ "$INSTALL" = 1 ]; then
  ADB="$(command -v adb || true)"
  [ -n "$ADB" ] || ADB="$HOME/platform-tools/adb"
  ADDR="${SHIELD_ADDR:-192.168.0.155:5555}"
  "$ADB" connect "$ADDR" >/dev/null
  "$ADB" -s "$ADDR" install -r "$OUT_APK"
fi

[ "$AAB" = 1 ] || exit 0

# ---- App Bundle ----
BUNDLETOOL_VERSION=1.18.3
BUNDLETOOL_SHA256=a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29
KEY_ALIAS=k
BT="${BUNDLETOOL_JAR:-$REPO/../tools/bundletool-all-$BUNDLETOOL_VERSION.jar}"
VERSION_NAME="$(sed -nE 's/.*android:versionName="([^"]+)".*/\1/p' AndroidManifest.xml | head -1)"
OUT_AAB="${SHIELDHOME_AAB:-$REPO/../signature-tv-$VERSION_NAME.aab}"

if [ ! -f "$BT" ]; then
  command -v curl >/dev/null 2>&1 || die "bundletool not found at $BT and curl is missing"
  mkdir -p "$(dirname "$BT")"
  curl -fsSL -o "$BT.part" "https://github.com/google/bundletool/releases/download/$BUNDLETOOL_VERSION/bundletool-all-$BUNDLETOOL_VERSION.jar" || die "bundletool download failed"
  mv "$BT.part" "$BT"
fi
[ "$(sha256 "$BT")" = "$BUNDLETOOL_SHA256" ] || die "bundletool at $BT does not match the pinned SHA-256"
bundletool() { java -jar "$BT" "$@"; }

cd "$SRC"
B_DIR=out/bundle
rm -rf "$B_DIR" && mkdir -p "$B_DIR/mod/base/manifest" "$B_DIR/mod/base/dex"
# Proto-format resources and manifest (what a bundle stores).
tool aapt2 link --proto-format -o "$B_DIR/proto.apk" -I "$P" --manifest AndroidManifest.xml out/res.zip "${LINK_LIB_ARGS[@]}" --auto-add-overlay --custom-package com.chris.shieldhome "${EXTRA_ARGS[@]}"
# Unpack with jar (portable, replaces unzip) and move into base-module layout.
(cd "$B_DIR" && jar xf proto.apk)
mv "$B_DIR/AndroidManifest.xml" "$B_DIR/mod/base/manifest/AndroidManifest.xml"
[ -f "$B_DIR/resources.pb" ] && mv "$B_DIR/resources.pb" "$B_DIR/mod/base/resources.pb"
[ -d "$B_DIR/res" ] && mv "$B_DIR/res" "$B_DIR/mod/base/res"
cp out/dex/classes*.dex "$B_DIR/mod/base/dex/"
(cd "$B_DIR/mod/base" && jar cfM ../../base.zip .)
bundletool build-bundle --modules="$B_DIR/base.zip" --output="$B_DIR/unsigned.aab" --overwrite
cp "$B_DIR/unsigned.aab" "$OUT_AAB"
jarsigner -keystore "$KS" -storepass:env SHIELDHOME_KEYSTORE_PASS "$OUT_AAB" "$KEY_ALIAS" >/dev/null
jarsigner -verify "$OUT_AAB" | grep -q "jar verified" || die "bundle signature verification failed"
bundletool validate --bundle="$OUT_AAB" >/dev/null || die "bundletool validate failed"
rm -f "$B_DIR/universal.apks"
PASS_TMP="$(mktemp)"; chmod 600 "$PASS_TMP"; trap 'rm -f "$PASS_TMP"' EXIT
printf '%s\n' "$SHIELDHOME_KEYSTORE_PASS" > "$PASS_TMP"
bundletool build-apks --bundle="$OUT_AAB" --output="$B_DIR/universal.apks" --mode=universal \
  --ks="$KS" --ks-pass="file:$(winpath "$PASS_TMP")" --ks-key-alias="$KEY_ALIAS" >/dev/null || die "build-apks failed"
(cd "$B_DIR" && rm -rf apks && mkdir apks && cd apks && jar xf ../universal.apks)
[ -f "$B_DIR/apks/universal.apk" ] || die "universal APK missing from the APK set"
rm -f "$PASS_TMP"
tool apksigner verify "$B_DIR/apks/universal.apk" || die "universal APK signature invalid"
echo "App Bundle: $OUT_AAB (validated; universal APK OK)"
ls -la "$OUT_AAB"
