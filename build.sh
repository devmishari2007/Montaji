#!/usr/bin/env bash
# Build Montaji.apk without Gradle, using Android build-tools
# directly (aapt2 + javac + d8 + zipalign + apksigner).
# Requirements: JDK 17, Android SDK platforms;android-36 +
# build-tools;36.0.0, curl + python3 (first build only, to fetch
# the pinned binary libraries via fetch-deps.sh).
# Signing: on first build a builder key (montaji-release.p12 +
# signing.properties) is generated in this folder. Keep both private and
# backed up: future versions must be signed with the same key to install
# over this one. Builds from this source are not signed with the
# developer's official key and cannot update an official install.
set -euo pipefail
cd "$(dirname "$0")"
./fetch-deps.sh

if [ -z "${ANDROID_HOME:-}" ]; then
  for cand in "$HOME/Android/Sdk" "$HOME/workspace/android-toolchain/sdk" /opt/android-sdk; do
    if [ -d "$cand" ]; then ANDROID_HOME="$cand"; break; fi
  done
fi
if [ -x "$HOME/workspace/android-toolchain/jdk/bin/java" ]; then
  export JAVA_HOME="$HOME/workspace/android-toolchain/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
BT="$ANDROID_HOME/build-tools/36.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-36/android.jar"
OUT="${1:-./Montaji.apk}"
VERSION_CODE="${VERSION_CODE:-4}"
VERSION_NAME="${VERSION_NAME:-3.1}"

rm -rf build/classes build/dex build/gen build/aar
mkdir -p build/classes build/dex build/gen build/aar \
  "$(dirname "$OUT")"

echo "==> Extracting AARs"
AAR_CLASSES=()
RES_ZIPS=()
for aar in libs/*.aar; do
  name=$(basename "$aar" .aar)
  mkdir -p "build/aar/$name"
  (cd "build/aar/$name" && unzip -qo "$OLDPWD/$aar" \
      classes.jar 'res/*' 2>/dev/null || true)
  if [ -f "build/aar/$name/classes.jar" ]; then
    AAR_CLASSES+=("build/aar/$name/classes.jar")
  fi
  if [ -d "build/aar/$name/res" ] && \
     [ -n "$(find "build/aar/$name/res" -type f | head -1)" ]; then
    "$BT/aapt2" compile --dir "build/aar/$name/res" \
      -o "build/aar/$name-res.zip"
    RES_ZIPS+=("build/aar/$name-res.zip")
  fi
done

echo "==> Compiling app resources"
"$BT/aapt2" compile --dir res -o build/res.zip

echo "==> Linking APK"
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --extra-packages androidx.media3.effect:androidx.media3.exoplayer:androidx.annotation.experimental \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  build/res.zip "${RES_ZIPS[@]}"

JARS=(libs/*.jar)
CP="$ANDROID_JAR"
for j in "${JARS[@]}" "${AAR_CLASSES[@]}"; do CP="$CP:$j"; done

echo "==> Compiling Java"
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -classpath "$CP" \
  -d build/classes @build/sources.txt
(cd build/classes && jar cf ../classes.jar .)

echo "==> Dexing (app + Media3 + ONNX Runtime Java API + deps)"
"$BT/d8" --release --min-api 26 --lib "$ANDROID_JAR" \
  --output build/dex build/classes.jar \
  "${AAR_CLASSES[@]}" "${JARS[@]}"
ls -l build/dex

echo "==> Packaging dex + native ONNX Runtime"
python3 - <<'PY'
import zipfile, shutil, glob, os
shutil.copy('build/unsigned.apk', 'build/with-dex.apk')
with zipfile.ZipFile('build/with-dex.apk', 'a',
                     zipfile.ZIP_DEFLATED) as z:
    for dex in sorted(glob.glob('build/dex/classes*.dex')):
        z.write(dex, os.path.basename(dex))
    for so in sorted(glob.glob('libs/jni/*/*.so')):
        parts = so.split('/')
        # Native libs stored uncompressed for direct mapping.
        z.write(so, 'lib/%s/%s' % (parts[-2], parts[-1]),
                compress_type=zipfile.ZIP_STORED)
PY

echo "==> Aligning"
"$BT/zipalign" -f -p 4 build/with-dex.apk build/aligned.apk

if [ ! -f signing.properties ]; then
  echo "==> Generating signing password (keep private)"
  python3 - <<'PY'
import secrets
with open('signing.properties', 'w') as f:
    f.write('storepass=' + secrets.token_urlsafe(24) + '\n')
    f.write('alias=montaji\n')
PY
  chmod 600 signing.properties
fi
STOREPASS=$(grep '^storepass=' signing.properties | cut -d= -f2-)
ALIAS=$(grep '^alias=' signing.properties | cut -d= -f2-)

if [ ! -f montaji-release.p12 ]; then
  echo "==> Generating release keystore"
  keytool -genkeypair -keystore montaji-release.p12 \
    -storetype PKCS12 \
    -storepass "$STOREPASS" -keypass "$STOREPASS" \
    -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Montaji,O=Dev Mishari,C=YE"
  chmod 600 montaji-release.p12
fi

echo "==> Signing"
"$BT/apksigner" sign --ks montaji-release.p12 \
  --ks-pass "pass:$STOREPASS" --key-pass "pass:$STOREPASS" \
  --ks-key-alias "$ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT" build/aligned.apk

"$BT/apksigner" verify --verbose "$OUT"
"$BT/aapt2" dump badging "$OUT" | head -8
echo "APK ready: $OUT"
ls -lh "$OUT"
