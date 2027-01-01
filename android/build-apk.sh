#!/usr/bin/env bash
# Manual debug APK build (no Gradle daemon): kotlinc + aapt2 + d8 + apksigner.
# Env: JAVA_HOME, ANDROID_HOME, KOTLINC_HOME, ZXING_JAR
set -euo pipefail
cd "$(dirname "$0")"
JAVA_HOME="${JAVA_HOME:-$HOME/workspace/.toolchain/jdk-17.0.21.1+2}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/.toolchain/android-sdk}"
KOTLINC_HOME="${KOTLINC_HOME:-$HOME/workspace/.toolchain/kotlinc}"
ZXING_JAR="${ZXING_JAR:-$HOME/workspace/.toolchain/zxing-core.jar}"
export JAVA_HOME; export PATH="$JAVA_HOME/bin:$PATH"
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
OUT=build/manual; rm -rf "$OUT"; mkdir -p "$OUT"
find app/src/main/java -name '*.kt' > "$OUT/sources.txt"
JAVA_OPTS="-Xmx640m" "$KOTLINC_HOME/bin/kotlinc" @"$OUT/sources.txt" \
  -classpath "$ANDROID_JAR:$ZXING_JAR" -jvm-target 17 -d "$OUT/classes.jar"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT" \
  "$OUT/classes.jar" "$ZXING_JAR" "$KOTLINC_HOME/lib/kotlin-stdlib.jar"
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml "$OUT/res.zip" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 2 --version-name 0.1.1
(cd "$OUT" && zip -q unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore debug.keystore -storepass android \
    -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=BikeGauge Debug" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out BikeGauge.apk "$OUT/aligned.apk"
"$BT/apksigner" verify BikeGauge.apk
ls -la BikeGauge.apk
