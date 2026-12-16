#!/bin/sh
# Build j8_hostcheck for both ABIs.
#
# The point of building it twice is the comparison: the armv7 binary must report
# BLOCKED and the arm64 binary must report the /system/lib64 and app_process64
# gates. On a supported phone, run the arm64 one; on the J8, run the armv7 one.
#
# Needs an Android NDK. Set ANDROID_NDK_HOME, or ANDROID_HOME with an ndk/ dir.
set -eu

DIR=$(cd "$(dirname "$0")" && pwd)
ANDROID_HOME=${ANDROID_HOME:-/opt/android-sdk}

if [ -n "${ANDROID_NDK_HOME:-}" ]; then
    NDK=$ANDROID_NDK_HOME
else
    NDK=$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1)
fi
[ -n "${NDK:-}" ] || { echo "no NDK: set ANDROID_NDK_HOME" >&2; exit 1; }
[ -d "$NDK" ] || { echo "NDK not found at $NDK" >&2; exit 1; }

TOOLCHAIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
[ -d "$TOOLCHAIN" ] || { echo "no toolchain at $TOOLCHAIN" >&2; exit 1; }

# API 29: the J8's own level. Building at 29 keeps the binary loadable there.
build() {
    cc=$1; out=$2
    echo "building $out with $cc"
    "$TOOLCHAIN/$cc" -static -O2 -Wall -Wextra -o "$DIR/$out" "$DIR/j8_hostcheck.c"
    "$TOOLCHAIN/llvm-strip" "$DIR/$out"
    ls -l "$DIR/$out"
}

build armv7a-linux-androideabi29-clang j8_hostcheck-arm
build aarch64-linux-android29-clang j8_hostcheck-arm64

echo
echo "done. push and run, e.g.:"
echo "  adb push $DIR/j8_hostcheck-arm /data/local/tmp/ && adb shell /data/local/tmp/j8_hostcheck-arm"
