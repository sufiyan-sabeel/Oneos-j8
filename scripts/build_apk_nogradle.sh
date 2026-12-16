#!/bin/sh
# Build the diagnostic APK with the Android build-tools directly, without Gradle.
#
# WHY THIS EXISTS
#   GitHub Actions builds this app with Gradle (see
#   .github/workflows/build-j8-apk.yml) and that is the supported path. This
#   script is for machines where the Gradle daemon cannot run — for example a
#   container with a ~1.5 GB memory limit, where `gradle :app:assembleDebug`
#   dies with "could not reserve enough space". It performs the same steps AGP
#   would: aapt2 compile/link, javac, d8, zipalign, apksigner.
#
#   It produces the same applicationId, minSdk, targetSdk, versionCode and
#   versionName as app/build.gradle.kts. If you change one, change both — or
#   build with Gradle.
#
# Usage:
#   sh scripts/build_apk_nogradle.sh [output-dir]
#
# Needs: JDK 17+, ANDROID_HOME with platforms/android-34 and build-tools/34.0.0.
set -eu

ROOT=$(cd "$(dirname "$0")/.." && pwd)
OUT=${1:-$ROOT/dist-nogradle}

ANDROID_HOME=${ANDROID_HOME:?set ANDROID_HOME}
PLATFORM=${PLATFORM:-android-34}
BUILD_TOOLS=${BUILD_TOOLS:-34.0.0}
BT=$ANDROID_HOME/build-tools/$BUILD_TOOLS
AJ=$ANDROID_HOME/platforms/$PLATFORM/android.jar

APP_ID=com.oneos.j8.diagnostic

# Read the version and SDK levels out of app/build.gradle.kts so this script and
# Gradle can never disagree about them.
GRADLE_FILE="$ROOT/app/build.gradle.kts"
read_gradle() {
    sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*\"\([^\"]*\)\".*/\1/p" "$GRADLE_FILE" | head -1
}
VERSION_CODE=$(sed -n 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*\([0-9]*\).*/\1/p' "$GRADLE_FILE" | head -1)
VERSION_NAME=$(read_gradle versionName)
MIN_SDK=$(sed -n 's/^[[:space:]]*minSdk[[:space:]]*=[[:space:]]*\([0-9]*\).*/\1/p' "$GRADLE_FILE" | head -1)
TARGET_SDK=$(sed -n 's/^[[:space:]]*targetSdk[[:space:]]*=[[:space:]]*\([0-9]*\).*/\1/p' "$GRADLE_FILE" | head -1)

for v in VERSION_CODE VERSION_NAME MIN_SDK TARGET_SDK; do
    eval "val=\$$v"
    [ -n "$val" ] || { echo "could not read $v from $GRADLE_FILE" >&2; exit 1; }
done
echo "version $VERSION_NAME ($VERSION_CODE), minSdk $MIN_SDK, targetSdk $TARGET_SDK" 

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$AJ"; do
    [ -e "$f" ] || { echo "missing: $f" >&2; exit 1; }
done
command -v javac >/dev/null || { echo "javac not on PATH" >&2; exit 1; }
command -v keytool >/dev/null || { echo "keytool not on PATH" >&2; exit 1; }

# Keep the JVM small: this is the reason Gradle cannot run on such machines.
JOPTS="-Xmx700m -XX:MaxMetaspaceSize=192m -XX:CompressedClassSpaceSize=64m -XX:ReservedCodeCacheSize=48m"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT INT TERM
echo "work dir: $WORK"

mkdir -p "$OUT" "$WORK/compiled" "$WORK/classes" "$WORK/gen" "$WORK/dex"

echo "== 1/7 aapt2 compile"
"$BT/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$WORK/compiled/"

echo "== 2/7 aapt2 link"
# AGP puts the package in the namespace, not the manifest; aapt2 wants it here.
sed "s|<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">|<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"$APP_ID\">|" \
    "$ROOT/app/src/main/AndroidManifest.xml" > "$WORK/AndroidManifest.xml"
"$BT/aapt2" link \
    -o "$WORK/base.apk" \
    -I "$AJ" \
    --manifest "$WORK/AndroidManifest.xml" \
    --java "$WORK/gen" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    "$WORK"/compiled/*.flat

echo "== 3/7 BuildConfig (AGP normally generates this)"
cat > "$WORK/gen/BuildConfig.java" <<EOF
package $APP_ID;
public final class BuildConfig {
    public static final String APPLICATION_ID = "$APP_ID";
    public static final String VERSION_NAME = "$VERSION_NAME";
    public static final int VERSION_CODE = $VERSION_CODE;
}
EOF

echo "== 4/7 javac"
javac --release 11 -Xlint:all,-options -classpath "$AJ" \
    -d "$WORK/classes" \
    $(find "$ROOT/app/src/main/java" -name '*.java') \
    $(find "$WORK/gen" -name '*.java')

echo "== 4b/7 native probe (armeabi-v7a and arm64-v8a)"
NDK=${ANDROID_NDK_HOME:-$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1)}
mkdir -p "$WORK/jni/armeabi-v7a" "$WORK/jni/arm64-v8a"
if [ -n "${NDK:-}" ] && [ -d "$NDK" ]; then
    CBIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
    CSYS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include
    for abi_triple in "armeabi-v7a:armv7a-linux-androideabi${MIN_SDK}" "arm64-v8a:aarch64-linux-android${MIN_SDK}"; do
        abi=${abi_triple%%:*}
        triple=${abi_triple##*:}
        "$CBIN/$triple-clang" -shared -fPIC -O2 -Wall -Wextra -Werror \
            -fvisibility=hidden -I"$CSYS" \
            -o "$WORK/jni/$abi/libj8probe.so" \
            "$ROOT/app/src/main/cpp/j8probe.c" -llog
        "$CBIN/llvm-strip" "$WORK/jni/$abi/libj8probe.so"
        echo "   $abi: $(wc -c < "$WORK/jni/$abi/libj8probe.so") bytes"
    done
else
    echo "   no NDK found: the APK will ship without the native probe" >&2
fi

echo "== 5/7 d8"
java $JOPTS -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
    --lib "$AJ" \
    --min-api "$MIN_SDK" \
    --output "$WORK/dex" \
    $(find "$WORK/classes" -name '*.class')

echo "== 6/7 package"
cp "$WORK/base.apk" "$WORK/unsigned.apk"
( cd "$WORK/dex" && zip -q "$WORK/unsigned.apk" classes.dex )
if [ -d "$WORK/jni" ]; then
    ( cd "$WORK" && zip -q -r "$WORK/unsigned.apk" jni && \
      zip -q "$WORK/unsigned.apk" jni/armeabi-v7a/libj8probe.so 2>/dev/null || true )
    # Android looks for native libraries under lib/<abi>/, not jni/<abi>/.
    ( cd "$WORK" && mkdir -p lib && cp -R jni/* lib/ && zip -q -r "$WORK/unsigned.apk" lib && zip -q -d "$WORK/unsigned.apk" "jni/*" >/dev/null 2>&1 || true )
fi
"$BT/zipalign" -p -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

echo "== 7/7 sign"
KS=${ONEOS_KEYSTORE_FILE:-$WORK/debug.keystore}
if [ ! -f "$KS" ]; then
    keytool -genkeypair -v -keystore "$KS" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
    echo "   generated a debug keystore (not for distribution)"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:${ONEOS_KEYSTORE_PASSWORD:-android} \
    --key-pass pass:${ONEOS_KEY_PASSWORD:-android} \
    --ks-key-alias ${ONEOS_KEY_ALIAS:-androiddebugkey} \
    --out "$OUT/OneOS-J8-Diagnostic-debug.apk" "$WORK/aligned.apk"

echo
ls -l "$OUT"
echo "built: $OUT/OneOS-J8-Diagnostic-debug.apk"
