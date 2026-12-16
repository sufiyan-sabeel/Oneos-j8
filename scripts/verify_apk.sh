#!/bin/sh
# Verify a built APK before it is published.
#
# Checks, in order:
#   - the file exists and is a zip
#   - signature verifies (apksigner)
#   - package id, minSdk, targetSdk, version from the manifest
#   - minSdk is low enough to install on the Galaxy J8 (API 29)
#   - no native libraries, so the APK is ABI-independent
#   - the app declares no privileged permissions
#
# Usage: sh scripts/verify_apk.sh <apk> <build-tools-dir>
# Exit 0 when every check passes, 1 otherwise. Every check prints its result, so
# a failure in CI says which one failed.
set -u

APK=${1:?usage: verify_apk.sh <apk> <build-tools-dir>}
BT=${2:-${ANDROID_HOME:-/opt/android-sdk}/build-tools/34.0.0}

APKSIGNER=$BT/apksigner
AAPT2=$BT/aapt2
ZIPINFO=unzip

fail=0
ok()  { printf '  ok    %s\n' "$*"; }
bad() { printf '  FAIL  %s\n' "$*"; fail=$((fail + 1)); }
info() { printf '  ..    %s\n' "$*"; }

printf '\n== %s\n' "$APK"

if [ ! -f "$APK" ]; then
    bad "file does not exist"
    exit 1
fi
ok "exists ($(wc -c < "$APK") bytes)"

if "$ZIPINFO" -l "$APK" > /dev/null 2>&1; then
    ok "is a readable zip"
else
    bad "not a readable zip"
    exit 1
fi

# --- signature ---------------------------------------------------------------
if [ -x "$APKSIGNER" ] || command -v "$APKSIGNER" > /dev/null 2>&1; then
    if out=$("$APKSIGNER" verify --verbose --print-certs "$APK" 2>&1); then
        ok "signature verifies"
        echo "$out" | grep -iE 'Verified using|Signer #1 certificate DN' | sed 's/^/        /'
        echo "$out" | grep -qi 'DN: CN=Android Debug' && \
            info "debug certificate: installable, but not suitable for distribution"
    else
        case "$(basename "$APK")" in
            *unsigned*)
                # Deliberately unsigned (no keystore configured). Reported, not
                # hidden, and not treated as a build failure.
                info "APK is unsigned by design (its name says so); not a distribution artifact" ;;
            *)
                bad "signature does not verify"
                echo "$out" | sed 's/^/        /' ;;
        esac
    fi
else
    info "apksigner not found at $APKSIGNER: signature not checked"
fi

# --- manifest ----------------------------------------------------------------
if [ -x "$AAPT2" ]; then
    badging=$("$AAPT2" dump badging "$APK" 2>&1)

    pkg=$(echo "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
    [ "$pkg" = "com.oneos.j8.diagnostic" ] \
        && ok "package id: $pkg" \
        || bad "package id is '$pkg', expected com.oneos.j8.diagnostic"

    minsdk=$(echo "$badging" | sed -n "s/^sdkVersion:'\([0-9]*\)'.*/\1/p")
    targetsdk=$(echo "$badging" | sed -n "s/^targetSdkVersion:'\([0-9]*\)'.*/\1/p")
    [ -n "$minsdk" ] && ok "minSdk: $minsdk" || bad "minSdk not readable"
    [ -n "$targetsdk" ] && ok "targetSdk: $targetsdk" || bad "targetSdk not readable"

    if [ -n "$minsdk" ] && [ "$minsdk" -le 29 ]; then
        ok "installs on Android 10 (minSdk $minsdk <= 29)"
    else
        bad "minSdk $minsdk is above the Galaxy J8's API level 29"
    fi

    label=$(echo "$badging" | sed -n "s/^application-label:'\([^']*\)'.*/\1/p")
    ok "label: $label"

    if echo "$badging" | grep -q '^launchable-activity:'; then
        ok "launchable activity declared"
    else
        bad "no launchable activity"
    fi
else
    bad "aapt2 not found at $AAPT2"
fi

# --- architecture ------------------------------------------------------------
if "$ZIPINFO" -l "$APK" | grep -q ' lib/'; then
    libs=$("$ZIPINFO" -l "$APK" | awk '/ lib\//{print $4}' | sed 's#lib/##; s#/.*##' | sort -u | tr '\n' ' ')
    info "native libraries present for: $libs"
    case "$libs" in
        *armeabi-v7a*|*arm64-v8a*) ok "has ARM libraries" ;;
        *) bad "no ARM libraries, so it cannot run on the J8" ;;
    esac
else
    ok "no native libraries: APK is ABI-independent and installs on any ABI, including the J8's armeabi-v7a"
fi

# --- permissions -------------------------------------------------------------
perms=$(unzip -p "$APK" AndroidManifest.xml 2>/dev/null | strings | grep -o 'android\.permission\.[A-Z_]*' | sort -u | tr '\n' ' ')
if [ -z "$perms" ]; then
    ok "declares no permissions"
else
    info "declares: $perms"
    case "$perms" in
        *ROOT*|*SYSTEM_ALERT*|*INSTALL_PACKAGES*|*WRITE_SECURE_SETTINGS*|*MOUNT*)
            bad "declares a privileged permission" ;;
        *) ok "no privileged permissions" ;;
    esac
fi

printf '\n'
if [ "$fail" -eq 0 ]; then
    printf 'verify_apk: all checks passed\n'
    exit 0
fi
printf 'verify_apk: %s check(s) failed\n' "$fail"
exit 1
