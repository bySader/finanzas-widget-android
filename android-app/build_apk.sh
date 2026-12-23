#!/usr/bin/env bash
set -euo pipefail

SDK_ROOT="/opt/android-sdk"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-34/android.jar"

APP_DIR="/home/antigravity/finanzas-widget-android/android-app"
OUT_APK="/home/antigravity/finanzas-widget-android/MisFinanzasWidget.apk"
BUILD_DIR="$APP_DIR/build"

rm -rf "$BUILD_DIR"
rm -f "${OUT_APK}.idsig" "$APP_DIR/res/drawable/ic_launcher.xml"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex"

echo "[0/6] Generando iconos raster PNG (mdpi..xxxhdpi) y widget_preview.png..."
python3 "$APP_DIR/generate_assets.py"

echo "[1/6] Compilando recursos con aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$APP_DIR/res" -o "$BUILD_DIR/res.zip"

echo "[2/6] Enlazando recursos y AndroidManifest.xml (minSdk=23, targetSdk=34)..."
"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD_DIR/unaligned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --java "$BUILD_DIR/gen" \
  --auto-add-overlay \
  -A "$APP_DIR/assets" \
  "$BUILD_DIR/res.zip"

echo "[3/6] Compilando código fuente Java (bytecode Java 8 compatible con API 23+)..."
javac --release 8 -Xlint:-options \
  -encoding UTF-8 \
  -cp "$ANDROID_JAR" \
  -d "$BUILD_DIR/classes" \
  "$BUILD_DIR/gen/com/finanzas/widget/R.java" \
  "$APP_DIR/src/com/finanzas/widget/"*.java

echo "[4/6] Generando bytecode Dalvik (classes.dex, min-api 23) con d8..."
mapfile -t CLASS_FILES < <(find "$BUILD_DIR/classes" -name '*.class' | sort)
"$BUILD_TOOLS/d8" \
  --lib "$ANDROID_JAR" \
  --min-api 23 \
  --output "$BUILD_DIR/dex" \
  "${CLASS_FILES[@]}"

python3 -c '
import zipfile, sys
with zipfile.ZipFile(sys.argv[1], "a") as zf:
    zf.write(sys.argv[2], "classes.dex", compress_type=zipfile.ZIP_STORED)
' "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/dex/classes.dex"

echo "[5/6] Alineando APK a 4 bytes / páginas con zipalign..."
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Firmando APK (v1 + v2 + v3, min-sdk 23) con apksigner..."
KEYSTORE="$APP_DIR/finanzas-signing.jks"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair \
    -v \
    -keystore "$KEYSTORE" \
    -alias finanzas_key \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass finanzas2026 \
    -keypass finanzas2026 \
    -dname "CN=MisFinanzas, OU=Personal, O=Finanzas, L=MX, S=MX, C=MX" >/dev/null 2>&1
fi

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias finanzas_key \
  --ks-pass pass:finanzas2026 \
  --key-pass pass:finanzas2026 \
  --min-sdk-version 23 \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT_APK" \
  "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/zipalign" -c -v 4 "$OUT_APK" >/dev/null
"$BUILD_TOOLS/apksigner" verify --verbose "$OUT_APK"
ls -lh "$OUT_APK"
echo "APK universal listo en: $OUT_APK"
