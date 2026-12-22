#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_JAR="${ANDROID_JAR:-$HOME/.android-sdk/android-34/android.jar}"
KEYSTORE="$HOME/.android-sdk/jarvis-debug.keystore"
BUILD_DIR="$APP_DIR/build"
DIST_DIR="$APP_DIR/dist"
LIBS_DIR="$APP_DIR/libs"
CACHE_DIR="$BUILD_DIR/libs_cache"
CLEAN_BUILD=0
if [ "${1:-}" = "--clean" ]; then
  CLEAN_BUILD=1
fi

if [ ! -f "$SDK_JAR" ]; then
  echo "ERROR: android.jar not found at $SDK_JAR"
  exit 1
fi

if [ "$CLEAN_BUILD" -eq 1 ]; then
  rm -rf "$BUILD_DIR"
fi
rm -rf "$BUILD_DIR/classes" "$BUILD_DIR/app_dex" "$BUILD_DIR/dex" "$BUILD_DIR/gen" "$BUILD_DIR/merged_assets"
mkdir -p "$BUILD_DIR/compiled" "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/app_dex" "$BUILD_DIR/dex" "$BUILD_DIR/merged_assets" "$DIST_DIR" "$CACHE_DIR/jars" "$CACHE_DIR/res_zips" "$CACHE_DIR/assets" "$CACHE_DIR/dex"

# Prepare third-party AAR/JAR assets, resources, compile classpath & pre-dexed cache
LIB_STAMP_FILE="$CACHE_DIR/.stamp"
CUR_LIB_STAMP=""
if [ -d "$LIBS_DIR" ]; then
  CUR_LIB_STAMP="$(ls -l --time-style=full-iso "$LIBS_DIR" 2>/dev/null | sha256sum | awk '{print $1}')"
fi

if [ ! -f "$LIB_STAMP_FILE" ] || [ "$(cat "$LIB_STAMP_FILE" 2>/dev/null || true)" != "$CUR_LIB_STAMP" ] || [ ! -f "$CACHE_DIR/dex/classes.dex" ]; then
  echo "[0/6] Refreshing LevelPlay/AndroidX AAR/JAR cache..."
  rm -rf "$CACHE_DIR/jars"/* "$CACHE_DIR/res_zips"/* "$CACHE_DIR/assets"/* "$CACHE_DIR/dex"/* "$CACHE_DIR/aar_unpacked" "$CACHE_DIR/native"
  mkdir -p "$CACHE_DIR/jars" "$CACHE_DIR/res_zips" "$CACHE_DIR/assets" "$CACHE_DIR/dex" "$CACHE_DIR/aar_unpacked" "$CACHE_DIR/native/lib/arm64-v8a"

  if [ -d "$LIBS_DIR" ]; then
    for jar in "$LIBS_DIR"/*.jar; do
      [ -f "$jar" ] && cp "$jar" "$CACHE_DIR/jars/"
    done
    idx=0
    for aar in "$LIBS_DIR"/*.aar; do
      [ -f "$aar" ] || continue
      idx=$((idx + 1))
      bname="$(basename "$aar" .aar)"
      udir="$CACHE_DIR/aar_unpacked/${idx}_${bname}"
      mkdir -p "$udir"
      unzip -q -o "$aar" -d "$udir"
      if [ -f "$udir/classes.jar" ]; then
        cp "$udir/classes.jar" "$CACHE_DIR/jars/aar_${idx}_${bname}.jar"
      fi
      if [ -d "$udir/libs" ]; then
        for subjar in "$udir/libs"/*.jar; do
          [ -f "$subjar" ] && cp "$subjar" "$CACHE_DIR/jars/sub_${idx}_$(basename "$subjar")"
        done
      fi
      if [ -d "$udir/assets" ]; then
        cp -rn "$udir/assets/." "$CACHE_DIR/assets/" 2>/dev/null || cp -r "$udir/assets/." "$CACHE_DIR/assets/"
      fi
      if [ -d "$udir/res" ] && [ -n "$(find "$udir/res" -type f 2>/dev/null | head -n 1)" ]; then
        aapt2 compile --dir "$udir/res" -o "$CACHE_DIR/res_zips/${idx}_${bname}.zip"
      fi
      if [ -d "$udir/jni/arm64-v8a" ]; then
        cp -f "$udir/jni/arm64-v8a"/*.so "$CACHE_DIR/native/lib/arm64-v8a/" 2>/dev/null || true
      fi
    done
  fi

  if [ -n "$(find "$CACHE_DIR/jars" -maxdepth 1 -name '*.jar' 2>/dev/null | head -n 1)" ]; then
    echo "  Pre-dexing external libraries (cached for fast incremental builds)..."
    d8 --intermediate --min-api 26 --lib "$SDK_JAR" --output "$CACHE_DIR/dex" "$CACHE_DIR/jars"/*.jar
  fi
  printf '%s' "$CUR_LIB_STAMP" > "$LIB_STAMP_FILE"
else
  echo "[0/6] Using cached LevelPlay/AndroidX AAR/JAR resources & dex"
fi

echo "[1/6] Compiling Android resources with aapt2..."
if [ ! -f "$BUILD_DIR/res.zip" ] || [ -n "$(find "$APP_DIR/res" -type f -newer "$BUILD_DIR/res.zip" 2>/dev/null | head -n 1)" ]; then
  aapt2 compile --dir "$APP_DIR/res" -o "$BUILD_DIR/res.zip"
else
  echo "  (cached res.zip up to date)"
fi

# Merge AAR assets + app assets (app assets override)
if [ -n "$(ls -A "$CACHE_DIR/assets" 2>/dev/null)" ]; then
  cp -r "$CACHE_DIR/assets/." "$BUILD_DIR/merged_assets/"
fi
cp -r "$APP_DIR/assets/." "$BUILD_DIR/merged_assets/"

echo "[2/6] Linking resources, assets and generating R.java..."
AAPT2_LINK_ARGS=(
  -o "$BUILD_DIR/unaligned.apk"
  -I "$SDK_JAR"
  --manifest "$APP_DIR/AndroidManifest.xml"
  --java "$BUILD_DIR/gen"
  -A "$BUILD_DIR/merged_assets"
  --extra-packages "com.ironsource.sdk.mediation:com.google.android.gms.common:androidx.lifecycle.runtime:androidx.startup:androidx.core"
  --auto-add-overlay
  -R "$BUILD_DIR/res.zip"
)
for rzip in "$CACHE_DIR/res_zips"/*.zip; do
  [ -f "$rzip" ] && AAPT2_LINK_ARGS+=(-R "$rzip")
done
aapt2 link "${AAPT2_LINK_ARGS[@]}"

echo "[3/6] Compiling Java sources..."
JAVAC_CP="$SDK_JAR"
for jar in "$CACHE_DIR/jars"/*.jar; do
  [ -f "$jar" ] && JAVAC_CP="$JAVAC_CP:$jar"
done
mapfile -t JAVA_FILES < <(find "$APP_DIR/src" "$BUILD_DIR/gen" -name "*.java")
javac \
  --release 11 \
  -cp "$JAVAC_CP" \
  -d "$BUILD_DIR/classes" \
  "${JAVA_FILES[@]}"

echo "[4/6] Converting bytecode & merging pre-dexed libraries with d8..."
mapfile -t CLASS_FILES < <(find "$APP_DIR/src" "$BUILD_DIR/gen" -name "*.java" >/dev/null && find "$BUILD_DIR/classes" -name "*.class")
d8 \
  --intermediate \
  --min-api 26 \
  --lib "$SDK_JAR" \
  --output "$BUILD_DIR/app_dex" \
  "${CLASS_FILES[@]}"

MERGE_INPUTS=("$BUILD_DIR/app_dex"/*.dex)
for ld in "$CACHE_DIR/dex"/*.dex; do
  [ -f "$ld" ] && MERGE_INPUTS+=("$ld")
done
d8 \
  --min-api 26 \
  --lib "$SDK_JAR" \
  --output "$BUILD_DIR/dex" \
  "${MERGE_INPUTS[@]}"

echo "[5/6] Packaging classes*.dex & native libs, aligning APK..."
cp "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/with_dex.apk"
(cd "$BUILD_DIR/dex" && zip -q -u "$BUILD_DIR/with_dex.apk" classes*.dex)
if [ -n "$(find "$CACHE_DIR/native/lib" -name '*.so' 2>/dev/null | head -n 1)" ]; then
  (cd "$CACHE_DIR/native" && zip -q -r -u "$BUILD_DIR/with_dex.apk" lib)
fi
python3 "$APP_DIR/align_apk.py" "$BUILD_DIR/with_dex.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Signing APK with apksigner..."
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass jarvis123 \
    -keypass jarvis123 \
    -alias jarvis \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=Israil, OU=Mobile, O=JarvisAI, L=Local, ST=IN, C=IN" >/dev/null 2>&1
fi

OUT_APK="$DIST_DIR/auto2d-studio.apk"
apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:jarvis123 \
  --key-pass pass:jarvis123 \
  --ks-key-alias jarvis \
  --out "$OUT_APK" \
  "$BUILD_DIR/aligned.apk"

cp -f "$OUT_APK" "$DIST_DIR/jarvis.apk"
apksigner verify --verbose "$OUT_APK"
ls -lh "$OUT_APK" "$DIST_DIR/jarvis.apk"
echo "SUCCESS: Built & signed $OUT_APK (and $DIST_DIR/jarvis.apk)"
