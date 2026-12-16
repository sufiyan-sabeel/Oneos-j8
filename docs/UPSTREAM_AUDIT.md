# Upstream audit — OneOS (github.com/fahadalijaved/OneOS)

Audited at commit on branch `main`, shallow clone, 2026-12-16.
All facts below were read from the source tree, not from the README. Where a fact is
an inference it says so.

Repository size: ~53 MB excluding `.git`; 302 Python files, 246 Kotlin files,
78 shell scripts, 56 smali files, 12 APKs, 7 DEX files.

---

## 1. What OneOS actually is

OneOS is **not** a launcher, a theme, or an emulator. It is a **second Android
userspace booted as a container on the stock kernel**, with the stock One UI
installation left untouched on disk.

The mechanism, in the project's own words (`switcher/README.md`, the inherited
OneLineage README):

> "OneLineage stages the GSI under `/data/local/tmp`, pivots into it as a
> container with its own zygote and system_server, and can hand the screen back
> to One UI."

and `README.md`:

> "The other system lives in a folder on the phone and starts on One UI's kernel
> as a container with its own zygote and system_server."

Nothing is flashed. There is no second partition, no custom kernel, no
bootloader unlock. The host kernel, vendor HALs, binder driver and several host
daemons are **shared** with the guest. That sharing is the whole design — and it
is also the source of every compatibility constraint in section 4.

### What is shared with the guest (and therefore must match)

From `docs/app/compat-safety-logs.md` §1.7:

> "The guest shares much more than vendor HALs with One UI: the property area,
> servicemanager, and host system daemons whose interfaces are not stable across
> Android releases (installd, ... also artd, netd, keystore2, statsd, logd)."

The upstream rule that follows is explicit and unforgiving:

| Check | OK | BLOCK |
|---|---|---|
| Guest SDK vs host SDK | equal | different |
| Guest ABI | `arm64-v8a` present | no arm64 |
| Vendor matrix | guest ships `compatibility_matrix.<host ro.vendor.api_level>.xml` | missing |
| installd | every guest method classified by the patcher | any unclassified |

---

## 2. Repository architecture

```
app-android/            Host app (Kotlin). Gradle 9.8.0, compileSdk 37, minSdk 31, targetSdk 36
  app/src/full/         "Full" edition: prepare, switch, manage
  app/src/probe/        "OneOS Probe" edition: device report only, no switching
  app/src/main/assets/probe/probe.sh      read-only root probe runner
  app/src/main/assets/probe/commands.list the complete list of root commands run
  app/src/full/assets/root/oneos_root.sh  root preflight + dispatch (the real gatekeeper)
  core/device/          FactProbe: reads the phone's facts
  core/root/            root engine, script staging, RootScript.kt
  core/safety/          HostInstalldTable, safety gates
  core/model/           Gates.kt, Cpu.kt, Profiles, FindingsBundle
  guest/                The OneOS app that runs *inside* the guest (root manager UI)

switcher/               The session engine (shell + native)
  assets/oneos_switch.sh   takeover orchestration, setenforce 0, host zygote stop
  assets/guest_prepare.sh  staging: loop-mount image, bind patched jars, relabel /data
  assets/guest_start.sh    runs inside the pivoted root: mounts, servicemanager, zygote
  assets/guest_props.sh    property virtualisation / restoration (needs resetprop)
  assets/return_to_oneui.sh hand the screen back
  assets/guest_runtime.sh, guest_root, guest_zygisk*, guest_vector.bundle
  native/                  C helpers, all built aarch64 only (see §4.3)
  overlays/                ~35 RRO overlay sources
  patches/                 jar/smali patchers (installd ABI, SystemUI, etc.)

scripts/                ~300 Python build/verify helpers (dex, smali, RRO, checks)
docs/                   compatibility, device table, guest runtime, per-system notes
reports/                devices.py — generates docs/devices.md from app reports
```

### Device support model

`docs/devices.json` is generated from `Profiles.BUILT_IN` (`DeviceList.kt`).
Each entry is `{id, model, codename, chip, form, systems[]}`. A device profile is
not "a phone that might work" — it is a tuple the root preflight compares against
`getprop` at every launch.

---

## 3. Execution pipeline (verified from code)

### 3.1 Prepare

`app-android/.../session/PrepareJob.kt` runs `guest_prepare.sh` as root. That
script:

1. Loop-mounts the guest image read-only and inspects it
   (`GuestImageInspector` rules in `docs/app/compat-safety-logs.md` §1.6):
   raw ext4 (superblock magic `0xEF53` at byte 1080), Android sparse, or erofs —
   **only ext4 is accepted today**; erofs is BLOCK.
2. Requires `ro.system.product.cpu.abilist64` = `arm64-v8a`.
3. Copies host `/system/lib64/*` libraries into the guest staging area for
   Samsung IMS, codecs, AI engine delegates (`guest_prepare.sh:746-780, 1071`).
4. Binds patched framework jars over the guest's own
   (`services_patched.jar`, `framework_patched.jar`, ...).
5. Derives `host_installd.table` from the **host's** `services.jar`
   (`IInstalld$Stub` transaction codes) and fails closed if the fingerprint,
   sha256 or method set does not match. Upstream jar set is built for API 36/37.
6. Relabels the staged `/data` tree like a real `/data`
   (`system_data_file`, per-package `app_data_file`).
7. Generates overlay idmaps and the guest property set.

### 3.2 Launch

`oneos_root.sh` is the gatekeeper. Every check below is a hard `refuse`:

| Check | Line | Refuses when |
|---|---|---|
| root | 1890 | not uid 0 |
| stage marker | 1893 | stage not prepared by this app build |
| model prefix | 1906 | `ro.product.model` not the profile's prefix |
| codename | 1907 | `ro.product.device` ≠ profile codename |
| SoC | 1908 | `ro.soc.model` ≠ profile chip |
| **Android SDK** | **1912-1913** | `ro.build.version.sdk` ≠ image SDK (`IMAGE_SDK=37`, line 140) |
| battery | 1948 | < 30 % and not charging |
| battery temp | 1950 | ≥ 42.0 °C |
| **free `/data`** | **1953** | < 11 811 160 064 bytes (11 GiB) |
| busybox / nsenter / setsid | 1962-1965 | missing at the root manager's paths |
| resetprop | 1966 | missing |
| `pm` answers | 1967 | — |

Then `oneos_switch.sh` puts SELinux permissive (`setenforce 0`, line 1204),
stops One UI's zygote, binds the guest root over, and `nsenter`/`pivot_root`s
into it. `guest_start.sh` pivots, mounts `/proc`, tmpfs over `/data_mirror`,
`/storage`, `/metadata`, starts the guest's `servicemanager`, then the guest
zygote through `zygote_exec`, then `system_server`, then overlay idmaps and
`artd`/`odrefresh`.

`zygote_exec` (`switcher/native/zygote_launcher.c`) is a drop-in for `init`:
it creates `/dev/socket/zygote` and `/dev/socket/usap_pool_primary`, passes them
as fds 3 and 4, points stdio at `/dev/null`, and execs `app_process64` with
class paths taken from its environment.

### 3.3 Return

`return_to_oneui.sh` restores One UI's properties with `resetprop`, unmounts the
bridges, sets `setenforce 1`, and restarts One UI's zygote. The return path is
the reason `resetprop` is a BLOCK-level dependency: without it One UI's props
are never restored.

---

## 4. Compatibility requirements, extracted

### 4.1 Host Android version

- `oneos_root.sh:140` — `IMAGE_SDK=37`
- `oneos_root.sh:1912-1913` — the host SDK must equal the image's SDK, with one
  exception: `a17_on_a16`, a tester path that runs an SDK 37 image on an SDK 36
  host. That exception is explicitly the *only* other pairing that starts.
- `docs/app/compat-safety-logs.md` §1.7 — "A different SDK is BLOCK and not
  WARN because the shared daemons are the risk that already deleted data once."

**Consequence: the host must be Android 16 (API 36) or Android 17 (API 37).**

### 4.2 Host userspace bitness

- `docs/app/compat-safety-logs.md` §1.7 — guest must have `arm64-v8a`; no arm64
  is BLOCK.
- `switcher/assets/guest_props.sh:2327` — "no guest gets a 32-bit zygote from
  OneOS, whatever its image ships."
- `guest_prepare.sh` binds host `/system/lib64/*` into the guest throughout.

**Consequence: the host must have a 64-bit Android userspace with
`/system/lib64`. A 32-bit-only userspace is not a degraded mode; it is
unsupported.**

### 4.3 Native helpers are aarch64-only

`switcher/native/build.sh` — every artifact is built with
`--target=aarch64-linux-android29` (or `android31` for the Bluetooth bridge).
There is no armv7 or arm64/x86 build path anywhere in the file.

Artifacts: `zygote_exec`, `socket_exec`, `oneos_essential_key`,
`oneos_bpf_ringbuf`, `oneos_btaudio`, `liboneos_sbaidl.so`,
`guest_zygisk*.so`, `guest_root`.

### 4.4 The host app itself

- `app-android/app/build.gradle.kts:510` — `compileSdk { version = release(37) }`
- `app-android/app/build.gradle.kts:514` — `minSdk = 31`
- `app-android/app/build.gradle.kts:515` — `targetSdk = 36`
- same floor in `:guest`, `:core:root`, `:core:device` (`minSdk = 31`)

**Consequence: the APK cannot be installed on anything below Android 12
(API 31).**

### 4.5 Kernel features actually required

Required and present on any Android 10 kernel: mount namespaces, `pivot_root`,
loop-mounted ext4, `unshare`, SELinux permissive toggle.

`binderfs` is *optional* — `guest_prepare.sh:430-432` attempts the mount with
`|| true` and falls back to `/dev/binder`. So an old kernel without binderfs is
not by itself a blocker.

`oneos_bpf_ringbuf` needs BPF ring buffers (Linux 5.8+), but it is only used on
the `oneui95-on-oneui8` tester path (`guest_prepare.sh:10706-10766`), not on the
core path.

### 4.6 CPU features

`core/model/.../Cpu.kt:155` — `COLOROS_REQUIRED = listOf("sve2", "sme")`.
ColorOS images WARN without SVE2/SME. Other images do not require them.

### 4.7 Root manager

`docs/app/compat-safety-logs.md` §1.4 — KernelSU (and forks), Magisk, or APatch.
Hard BLOCKs: no working `su`, no busybox, no `resetprop`.

---

## 5. Build and release

- Gradle **9.8.0** (`gradle/wrapper/gradle-wrapper.properties`), pinned by sha256.
- Kotlin plugin **2.4.21** on the shared build classpath (root `build.gradle.kts`).
- `compileSdk 37`, `minSdk 31`, `targetSdk 36`.
- NDK: `switcher/native/build.sh` takes `ANDROID_NDK_HOME` or the newest under
  `$ANDROID_HOME/ndk/*`.
- Java: project toolchain is Java 21; SESL9 lint registries need a Java 24+
  Gradle runtime (`docs/guest-runtime.md`, "Validation").
- Guest manager is built **before** the host app:
  `scripts/build-guest-manager.sh release` then
  `./gradlew :app:assembleFullRelease`.
- Release builds refuse a staged guest APK that differs from the
  `:guest` release artifact, and require the original OneOS signing key.
- `app/build.gradle.kts:738-820` verifies the probe APK: only
  `assets/probe/probe.sh` and `assets/probe/commands.list` may ship in it, it
  may declare only `INTERNET`, and no string may name the full app.

---

## 6. What the upstream project does *not* provide

1. **No Android 10 (API 29) anything.** No image, no profile, no patch, no
   payload. `IMAGE_SDK=37`, and the only exception path is 36.
2. **No 32-bit path.** Not for the host, not for the guest, not for a helper.
3. **No armv7 toolchain invocation.** `switcher/native/build.sh` is aarch64-only.
4. **No generic "add a device" mechanism.** Adding a device means adding a
   `Profiles.BUILT_IN` entry *and* a `pair_set`/file-set entry *and* (for a new
   Android version) a whole new payload family.
5. **No installer for an unrooted phone.** Every switching path needs root.

These are not oversights to work around; they are the architecture.

---

## 7. Source references used in this audit

| Fact | Path:line |
|---|---|
| Image SDK pinned to 37 | `app-android/app/src/full/assets/root/oneos_root.sh:140` |
| Host SDK must equal image SDK | `app-android/app/src/full/assets/root/oneos_root.sh:1912-1913` |
| Model / codename / SoC match | `app-android/app/src/full/assets/root/oneos_root.sh:1906-1908` |
| 11 GiB free `/data` | `app-android/app/src/full/assets/root/oneos_root.sh:1953` |
| busybox / nsenter / resetprop | `app-android/app/src/full/assets/root/oneos_root.sh:1962-1966` |
| minSdk 31 | `app-android/app/build.gradle.kts:514` |
| compileSdk 37 | `app-android/app/build.gradle.kts:510` |
| aarch64-only native build | `switcher/native/build.sh` |
| No 32-bit guest zygote | `switcher/assets/guest_props.sh:2327` |
| binderfs optional | `switcher/assets/guest_prepare.sh:430-432` |
| Guest must be arm64 | `docs/app/compat-safety-logs.md` §1.7 |
| Shared daemons / SDK equality | `docs/app/compat-safety-logs.md` §1.7 |
| installd ABI derivation | `docs/app/compat-safety-logs.md` §1.5 |
| Image families and container formats | `docs/app/compat-safety-logs.md` §1.6 |
| SELinux permissive for the session | `switcher/assets/oneos_switch.sh:1204` |
| zygote socket/exec contract | `switcher/native/zygote_launcher.c` |
| SVE2/SME for ColorOS | `app-android/core/model/src/main/kotlin/com/fahadali/oneos/core/model/Cpu.kt:155` |
| Probe is read-only | `app-android/app/src/main/assets/probe/commands.list` (header) |
