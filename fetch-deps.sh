#!/usr/bin/env bash
# Fetch the binary libraries/data this app builds against, from their
# official sources, pinned by SHA-256. They are not stored in this
# repository (text-only snapshot); build.sh runs this automatically
# when a file is missing. Re-running is safe: files whose hash already
# matches are skipped. Requires: curl, sha256sum, python3.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/fetch

fetch() {  # dest url sha256
  if [ -f "$1" ] && echo "$3  $1" | sha256sum -c - >/dev/null 2>&1; then
    echo "ok (cached) $1"; return
  fi
  echo "==> $1"
  mkdir -p "$(dirname "$1")"
  curl -fL --retry 3 -o "$1.part" "$2"
  echo "$3  $1.part" | sha256sum -c -
  mv "$1.part" "$1"
}

fetch "libs/media3-common-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-common/1.11.1/media3-common-1.11.1.aar" \
  "50813cf219c7c93ed8a32a750891ca6d1280729ecf7a90c49567adacd67ef31b"
fetch "libs/media3-container-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-container/1.11.1/media3-container-1.11.1.aar" \
  "930fca2f018f06f1d08c12599f8c97f31eddbd728edee5de06eb53a882f8fc54"
fetch "libs/media3-database-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-database/1.11.1/media3-database-1.11.1.aar" \
  "520e6f814e42a7d428db187ac073b453c0fcba0f4f5f4edd1cf33fafd2cfb740"
fetch "libs/media3-datasource-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-datasource/1.11.1/media3-datasource-1.11.1.aar" \
  "490fd23c7562a6a1183d63bf854b291ae3a77dce5a151450aa1937148c80c60b"
fetch "libs/media3-decoder-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-decoder/1.11.1/media3-decoder-1.11.1.aar" \
  "c3bcd704959026e0d644b0260f9e682a2e26e7357c2cf82d990bcb323f800d49"
fetch "libs/media3-effect-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-effect/1.11.1/media3-effect-1.11.1.aar" \
  "aacaf7d4cc410ee0e4fe731a1d1b156d22ce263a45bc6bf17a6dbd6f2182f0ab"
fetch "libs/media3-exoplayer-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-exoplayer/1.11.1/media3-exoplayer-1.11.1.aar" \
  "588592baec110837c33ce0c82bb76464203e6b0621177bbe5d88779001a6f1ed"
fetch "libs/media3-extractor-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-extractor/1.11.1/media3-extractor-1.11.1.aar" \
  "6b2d58d23a0c53425249d8b7c945600019d61a8b404c8fb8cd9ca860c5738508"
fetch "libs/media3-muxer-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-muxer/1.11.1/media3-muxer-1.11.1.aar" \
  "f68fa5996882a5f08ea0925463bc56e1c2b20ead3f556dadba24686fc4c979f1"
fetch "libs/media3-transformer-1.11.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/media3/media3-transformer/1.11.1/media3-transformer-1.11.1.aar" \
  "86cef51c2b7602a1bacd0c172e24fdd562b4601b616b56f3a39bb85ae1b46218"
fetch "libs/annotation-experimental-1.3.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-experimental/1.3.1/annotation-experimental-1.3.1.aar" \
  "e4d49dc3880b7b7437ea54ce71461e02897faa4e1ecc53e63ecadb1a14c20c9c"
fetch "libs/annotation-jvm-1.6.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.6.0/annotation-jvm-1.6.0.jar" \
  "60b10b5ef5769b79570172e015b8159405c92f034ba88b9391a977589c9deb4e"
fetch "libs/concurrent-futures-1.2.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/concurrent/concurrent-futures/1.2.0/concurrent-futures-1.2.0.jar" \
  "4810315a798690b5d3bb40c92bcd41c045fd2c36bbfc50b27cbac3d6a0eda190"
fetch "libs/exifinterface-1.3.6.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/exifinterface/exifinterface/1.3.6/exifinterface-1.3.6.aar" \
  "1804105e9e05fdd8f760413bad5de498c381aa329f4f9d94c851bc891ac654c6"
fetch "libs/failureaccess-1.0.2.jar" \
  "https://repo1.maven.org/maven2/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar" \
  "8a8f81cf9b359e3f6dfa691a1e776985c061ef2f223c9b2c80753e1b458e8064"
fetch "libs/guava-33.3.1-android.jar" \
  "https://repo1.maven.org/maven2/com/google/guava/guava/33.3.1-android/guava-33.3.1-android.jar" \
  "2c3e41d1b380f2044d257947a3aa82dabf3ae4b978622745254aa18b6cf89ab0"
fetch "libs/kotlin-stdlib-2.2.10.jar" \
  "https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.2.10/kotlin-stdlib-2.2.10.jar" \
  "9c67cc79efd6b9215b49d2a4308f5f3433537376c7c88e89bdd6729bd096e61a"
fetch "libs/kotlinx-coroutines-android-1.9.0.jar" \
  "https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-android/1.9.0/kotlinx-coroutines-android-1.9.0.jar" \
  "bd783acd2f9738845d58380f46f45b5cde95d0cb03027d56725338b26bfc4d72"
fetch "libs/kotlinx-coroutines-core-jvm-1.9.0.jar" \
  "https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.9.0/kotlinx-coroutines-core-jvm-1.9.0.jar" \
  "ad89c2892235e670f222d819cb3d81188143cb19a05b59df9889ae4269f5c70a"
fetch "libs/kotlinx-coroutines-guava-1.9.0.jar" \
  "https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-guava/1.9.0/kotlinx-coroutines-guava-1.9.0.jar" \
  "ca68323328a85a2df3c03429d5e7b124bc784f07fbace958399a5bba4118d7a0"
fetch "tests/json.jar" \
  "https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar" \
  "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"

# ONNX Runtime 1.20.0 (MIT): official onnxruntime-android AAR from Maven
# Central, verified as a whole; the Java API jar and the two ARM native
# libraries the app ships are extracted from it.
ORT_URL="https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.20.0/onnxruntime-android-1.20.0.aar"
ORT_SHA="07a8f71ef890afed8c6087a56220e6d558a492804276ee2dd7cb7f6262242027"
if [ ! -f libs/onnxruntime-1.20.0.jar ] || [ ! -f libs/jni/arm64-v8a/libonnxruntime.so ]; then
  echo "==> ONNX Runtime 1.20.0 AAR"
  curl -fL --retry 3 -o build/fetch/onnxruntime-android-1.20.0.aar "$ORT_URL"
  echo "$ORT_SHA  build/fetch/onnxruntime-android-1.20.0.aar" | sha256sum -c -
  python3 - <<'PYEOF'
import zipfile, os
z = zipfile.ZipFile('build/fetch/onnxruntime-android-1.20.0.aar')
os.makedirs('libs/jni/arm64-v8a', exist_ok=True)
os.makedirs('libs/jni/armeabi-v7a', exist_ok=True)
open('libs/onnxruntime-1.20.0.jar','wb').write(z.read('classes.jar'))
for abi in ('arm64-v8a','armeabi-v7a'):
    for name in ('libonnxruntime.so','libonnxruntime4j_jni.so'):
        open('libs/jni/%s/%s' % (abi, name),'wb').write(
            z.read('jni/%s/%s' % (abi, name)))
print('extracted ONNX Runtime jar + ARM native libraries')
PYEOF
fi

echo "All dependencies present and verified."
