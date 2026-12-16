# Building the diagnostic APK

## What gets built

One artifact: **`OneOS-J8-Diagnostic-debug.apk`** — a read-only device
diagnostic for the Galaxy J8 (SM-J810G). It is not a runtime and it contains no
OneOS code. See `APK_RELEASE_NOTES.md` for the full statement of what it does.

## Why there is an Android module at all

The rest of this repository is documentation, a device profile, a shell probe and
Python tooling — there was no Android application module. Rather than fabricate a
build of an app that did not exist, the diagnostic module in `app/` was written
for this repository, and it implements the same 14 gates as
`tools/j8_gates.py`. `scripts/check_gate_parity.py` fails CI if the two ever
disagree about which gates exist.

## Toolchain

| Component | Version | Why |
|---|---|---|
| JDK | 21 (Temurin) | upstream OneOS builds on JDK 21; the module emits Java 17 bytecode |
| Gradle | 8.7 | AGP 8.5.2 requires 8.7+; pinned in the workflow |
| AGP | 8.5.2 | pinned in the root `build.gradle.kts` |
| compileSdk | 34 | current stable platform on the runners |
| build-tools | 34.0.0 | matches compileSdk |
| minSdk | **29** | Android 10 — the app must install on the device it diagnoses |
| targetSdk | 34 | modern behaviour defaults; does not affect installability |
| NDK | **26.1.10909125** | builds `libj8probe.so` for armeabi-v7a and arm64-v8a |

The NDK is needed from 0.3.0 on: the capability probe in `app/src/main/cpp/`
is compiled by CMake for both ABIs, because the probe's whole value is that it
runs on the device it is measuring. `build.yml` installs the pinned NDK and
fails the build if either ABI is missing from the APK.

### No Gradle wrapper

There is no `gradlew` in this repository. The wrapper JAR is a binary, and this
environment had no JVM with enough memory to generate one (`gradle wrapper`
needs a working daemon; the sandbox has a 1.6 GB limit). Committing a JAR fetched
from elsewhere would be an unverified binary in the build path.

Instead the workflow pins Gradle **by version** through
`gradle/actions/setup-gradle`, which is reproducible and needs no committed
binary. If you want a wrapper, generate one on any machine with a normal JVM:

```sh
gradle wrapper --gradle-version 8.7 --distribution-type bin
```

and commit the four files it produces.

## Building locally

```sh
export ANDROID_HOME=$HOME/Android/Sdk
export JAVA_HOME=/path/to/jdk-21
sdkmanager --install "platforms;android-34" "build-tools;34.0.0"
gradle :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```

Then verify it:

```sh
sh scripts/verify_apk.sh app/build/outputs/apk/debug/app-debug.apk \
   "$ANDROID_HOME/build-tools/34.0.0"
```

## In CI

`.github/workflows/build-j8-apk.yml` runs four jobs:

| Job | What it does |
|---|---|
| `verify` | gate evaluation, memory model, gate parity, profile tests, host checks — no Android toolchain needed |
| `build` | JDK 21, SDK, Gradle 8.7, `assembleDebug` (+ `assembleRelease`), renames, `scripts/verify_apk.sh`, SHA-256, build report, uploads artifacts |
| `install-test` | boots an **API 29** emulator, installs the APK, launches it, and fails if the process is not running |
| `release` | on a `v*` tag only: publishes a GitHub Release with the APKs, checksums and build report |

The install test is the part that answers "does it install on Android 10". It is
an emulator, not a J8, and the report says so.

## Signing

- **Debug**: signed automatically with the standard Android debug key. Verifiable
  and installable; not for distribution.
- **Release**: signed only if the repository defines the four secrets below.
  Without them the release APK is published as `-unsigned` rather than being
  silently mislabelled.
- No keystore or secret is committed. `.gitignore` excludes `*.jks` and
  `*.keystore`.

### Setting up production signing (four commands, once)

Create a keystore outside the repository, then store it base64-encoded as a
secret. Keep an offline copy: losing it means future updates cannot be installed
over the app.

```sh
keytool -genkeypair -v -keystore oneos-release.jks \
  -alias oneos -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=OneOS J8 Diagnostic, O=OneOS, C=IN"

base64 -w0 oneos-release.jks > oneos-release.jks.b64

gh secret set ONEOS_KEYSTORE_BASE64  --repo <owner>/<repo> < oneos-release.jks.b64
gh secret set ONEOS_KEYSTORE_PASSWORD --repo <owner>/<repo>   # prompts
gh secret set ONEOS_KEY_ALIAS         --repo <owner>/<repo>   # prompts: oneos
gh secret set ONEOS_KEY_PASSWORD      --repo <owner>/<repo>   # prompts

rm oneos-release.jks.b64          # the secret now holds it
```

Then tag a release. The workflow writes the keystore to the runner's temp
directory for the length of one step, signs, verifies, and discards it:

```sh
git tag -a v0.2.1 -m "OneOS J8 Diagnostic 0.2.1"
git push origin v0.2.1
```

The release then carries `OneOS-J8-Diagnostic-release.apk` instead of the
`-unsigned` variant, and the release notes say which key signed it.

### Verifying a published APK yourself

```sh
apksigner verify --print-certs OneOS-J8-Diagnostic-debug.apk
aapt2 dump badging OneOS-J8-Diagnostic-debug.apk | head -3
sha256sum -c SHA256SUMS.txt
```

## Reproducibility

- Gradle, AGP, compileSdk and build-tools are all pinned.
- The module has **zero** third-party dependencies, so there is no dependency
  resolution to drift.
- `sha256sum` is published for every artifact.
- Debug APKs are not byte-reproducible (the debug key and timestamps vary), which
  is why the checksum is published per build rather than claimed as stable.

## Building without Gradle (fallback)

`scripts/build_apk_nogradle.sh` performs the same steps AGP would — aapt2
compile/link, javac, d8, zipalign, apksigner — for machines where the Gradle
daemon cannot start (a ~1.5 GB memory limit is enough to kill it). It is how the
APK in this repository's release notes was first produced and checked locally.

```sh
ANDROID_HOME=/path/to/sdk sh scripts/build_apk_nogradle.sh
sh scripts/verify_apk.sh dist-nogradle/OneOS-J8-Diagnostic-debug.apk \
   "$ANDROID_HOME/build-tools/34.0.0"
```

CI does not use it: Gradle is the supported path there, and AGP also produces the
R8-processed release variant. Keep the two in sync if you change
`applicationId`, `minSdk`, `targetSdk` or the version.

One code-level note that came out of this: `Gate.Verdict` is a set of static
instances rather than an `enum`, because build-tools 34's d8 (8.2.2) fails with an
internal `NullPointerException` on the enum when several classes are compiled
together. The Gradle path would have accepted the enum, but the simpler type is
also the more portable one.
