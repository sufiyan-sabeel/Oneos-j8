# Build instructions

Two separate things can be built here: **upstream OneOS** (to have a baseline)
and **the J8 host-side checks** (what this package actually adds). Only the
second one is buildable in this environment; the first needs a full Android SDK
and, for anything useful, a supported phone.

---

## 1. Upstream OneOS baseline

Read from the tree: `gradle-wrapper.properties`, `app-android/build.gradle.kts`,
`app-android/app/build.gradle.kts`, `switcher/native/build.sh`,
`docs/guest-runtime.md` §"Validation".

### Toolchain

| Component | Version | Where it is pinned |
|---|---|---|
| Gradle | **9.8.0** | `app-android/gradle/wrapper/gradle-wrapper.properties` (sha256 pinned) |
| Android Gradle Plugin | from `gradle/libs.versions.toml` | `app-android/gradle/libs.versions.toml` |
| Kotlin | **2.4.21** | root `app-android/build.gradle.kts` |
| compileSdk | **37** | `app/build.gradle.kts:510` |
| minSdk | **31** | `app/build.gradle.kts:514` |
| targetSdk | **36** | `app/build.gradle.kts:515` |
| JDK | 21 toolchain; **24+** for SESL9 lint | `docs/guest-runtime.md` §Validation |
| NDK | newest under `$ANDROID_HOME/ndk/*`, or `$ANDROID_NDK_HOME` | `switcher/native/build.sh` |

compileSdk 37 means the Android 17 platform must be installed. It is not on
Google's stable channel for every SDK manager version; expect to install it
manually or use a preview channel.

### Steps

```sh
# 1. native helpers (aarch64 only)
export ANDROID_NDK_HOME=$HOME/android-sdk/ndk/27.2.12479018   # any recent NDK
sh switcher/native/build.sh

# 2. the guest manager, before the host app
scripts/build-guest-manager.sh release

# 3. the host app
cd app-android
./gradlew :app:assembleFullRelease

# 4. the read-only probe edition
./gradlew :app:assembleProbeRelease
```

Release builds refuse a staged guest APK that differs from the `:guest` release
artifact, and need the original OneOS signing key. For a local test build use
`./gradlew :app:assembleFullDebug` — note that a debug-signed app cannot update
a production-signed installation.

### Checks upstream expects you to run

```sh
cd app-android
./gradlew :core:model:test :core:root:testDebugUnitTest :core:safety:test :guest:lintDebug
python3 scripts/test-guest-*.py          # run directly, not via unittest discovery
```

---

## 2. The J8 host-side checks (this package)

Nothing here needs the Android SDK, a phone, or any Python package.

```sh
sh devices/samsung/j8/verify.sh          # everything below, in one go
python3 tools/j8_gates.py                # gate table + verdict (exit 2 = blocked)
python3 devices/samsung/j8/tests/test_profile.py
```

### The probe, on the phone

Unrooted, over adb:

```sh
adb shell sh devices/samsung/j8/probes/j8_probe.sh > j8-probe.txt
```

Or copy it to the phone and run it in Termux. It is read-only.

### The native check

```sh
sh devices/samsung/j8/native/build.sh    # needs an NDK; builds armv7 and arm64
adb push devices/samsung/j8/native/j8_hostcheck-arm /data/local/tmp/
adb shell /data/local/tmp/j8_hostcheck-arm
```

Expected on the J8: `verdict BLOCKED`, exit 2. On a supported phone the arm64
build should report `HOSTABLE`.

---

## 3. What cannot be built here

| Output | Why not |
|---|---|
| A J8-compatible OneOS APK | It would need `minSdk 29` *and* a 32-bit guest family that does not exist. Building an APK that cannot run would be a fake result. |
| A diagnostic APK | No Android SDK in this environment. The shell probe covers the same facts without one, and installs nothing on the phone. |
| The upstream baseline APK | No Android SDK, no NDK, no compileSdk 37 platform. |
| `j8_hostcheck` binaries | No C toolchain or NDK here. The source is provided; `verify.sh` only checks it structurally. |

Each of these is a missing resource, not a missing effort. The commands above
are the exact ones to run where the resources exist.

---

## 4. Reproducibility notes

- Gradle is pinned by sha256 in the wrapper; do not bump it casually.
- The Kotlin version is set once, at the root, so AGP's built-in Kotlin
  compiles every module with the same 2.4.21.
- `switcher/assets/*.sha256` pin the staged binaries; the root preflight
  re-verifies them at every launch (`oneos_root.sh:1528-1537`). Any rebuild of a
  helper invalidates those checksums and the app must regenerate them.
- The installd table is derived per phone and per One UI build
  (`oneos_root.sh:1499-1522`); a One UI OTA invalidates it and every jar built
  from it.
