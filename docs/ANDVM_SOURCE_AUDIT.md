# AndVM source audit

Repository: `https://github.com/AndVM-Dev/AndVM.git`
Audited: 2026-12-16. Clone: `git clone --depth 1`, plus GitHub API for
releases, issues and metadata.

---

## 1. Headline finding

**There is no source code in the AndVM repository.** It contains one file, an
8-byte README, from one commit. The project ships as a **binary APK release**,
not as open source.

That makes several items in the brief unanswerable *from source*: build scripts,
dependencies, and the implementation of the virtualization architecture cannot
be read, because they are not published. What follows separates what the
repository and its published artifacts prove from what is only claimed.

| Question | Answer |
|---|---|
| Source available? | **No** — 8 bytes of README |
| Build system published? | **No** |
| Dependencies published? | **No** |
| License? | **None declared** on either repo → all rights reserved by default |
| Implementation inspectable? | **Yes, as a binary** — the APK can be unpacked and read |

---

## 2. Repository contents, exactly

```
$ git clone --depth 1 https://github.com/AndVM-Dev/AndVM.git
$ find . -path ./.git -prune -o -type f -print
./README.md
$ wc -c README.md
8 README.md
$ cat README.md
# AndVM
```

| Fact | Value |
|---|---|
| Created | 2026-10-17T22:40:42Z |
| Last push | 2026-10-17T22:43:29Z |
| Commits | 1 — `405d920` "Create README.md", author `AndVM-Dev <andvm.dev@gmail.com>`, Sun Oct 18 06:42:46 2026 +0800 |
| Branches | `main` only |
| Tags | `Android` → same commit `405d920` |
| Repo size (GitHub API) | **0 KB** |
| Stars / forks / open issues | 364 / 19 / 30 |
| License | **none** |
| Homepage | https://andvm.cn |

### Sibling repository

`AndVM-Dev/ROM` (58,996 KB) contains **only screenshots and a 5-byte README**
(`# ROM`). No source, no license. The screenshots are the useful part: they name
the guest systems the project targets.

```
Screenshots/AOSP/          AOSP-ARM64-GMS-Android-17-00..04.png
Screenshots/AluminiumOS/   AluminimOS-GSI-Android-17-00..06.jpg
Screenshots/AndVM ROM/     AndVM-Lite-Android-12-*, AndVM-Lite-Android-17-*
Screenshots/ColorOS/       ColorOS17_15_CN_*
Screenshots/Flyme/         Flyme12_22_CN_*
```

Every guest named in the only published artifact set is **ARM64**, and every
Android version is **12 or 17**.

### The one release

Tag `Android`, name "AndVM", created 2026-10-17T22:42:46Z, eight APK assets:

| Asset | Bytes |
|---|---|
| `AndVM-release.apk` | 181,373,427 |
| `AndVM-release_v0.0.10_BETA.apk` | 180,300,103 |
| `AndVM-release_v0.0.9_BETA.12.apk` | 179,373,697 |
| `AndVM-release_v0.0.9_BETA.11.apk` | 178,918,792 |
| `AndVM-release_v0.0.8_BETA.apk` | 162,361,941 |
| `AndVM-release_v0.0.7_BETA.apk` | 161,706,499 |
| `AndVM-release_v0.0.6_BETA.apk` | 152,916,073 |
| `AndVM-release_v0.0.5_BETA.apk` | 152,862,826 |

The release body is a 9,396-character Chinese changelog for 0.0.11 BETA (14).
It is the project's only published technical statement about the product.

---

## 3. What the changelog claims

Paraphrased from the 0.0.11 notes (translated), with the claims marked as
claims:

- "Host kernel engine" cold start improved by 25–48 % — **the phrase implies the
  guest runs on the host kernel**, i.e. a container, not a hypervisor.
- "Two virtual machine engines", both gaining precompiled system services.
- A "ROM adapter" that is upgraded to support more ROMs.
- **Both engines' compatibility with older ARM64 processors** improved, fixing
  ROMs that failed to boot on older devices "due to missing CPU instruction
  support".
- Virtual A/B partitions, APEX modules, NFC / secure element / card-reader
  service handling.
- Vulkan rendering and composition; 120 Hz frame pacing; floating window.
- Proxy handling under the host-kernel engine.

The only architecture words used are "host kernel engine" and "two engines".
Nothing in the changelog mentions a hypervisor, KVM, or a guest kernel.

---

## 4. What the binary proves

The APK can be read even though the source cannot. Unpacked with `aapt2` and
`unzip`, then `strings` over the native libraries.

### 4.1 Identity

| Property | Value |
|---|---|
| Package | `com.lerist.andvm` |
| versionName / versionCode | `0.0.11 BETA` / 14 |
| **minSdkVersion** | **29 (Android 10)** |
| **targetSdkVersion** | **37 (Android 17)** |
| compileSdkVersion | 37 |
| Native ABIs | **`arm64-v8a` only** — 102 `.so` files, no `armeabi-v7a` |
| Dex | 1 × `classes.dex`, 8.3 MB, R8-obfuscated (`La/a/a/a/D;`) |

### 4.2 No hypervisor

There is **no QEMU, no KVM, no crosvm, and no kernel image** anywhere in the
181 MB. The graphics stack is the Android emulator's *userspace* pieces:
`libgfxstream_backend.so`, `libandvm_composer_ranchu.so`,
`libandvm_guest_vulkan_ranchu.so`, and ANGLE (`libandvm_angle_egl/gles1/gles2`).
`ranchu` is the emulator's virtual device family, but here it is implemented in
process, not behind a hypervisor.

### 4.3 It is a container engine

`libandvm_sc.so` (42 MB) is the core. Strings in it:

| String | Occurrences |
|---|---|
| `erofs` | 585 |
| `unshare` | 25 (+30 `Unshare`) |
| `mount namespace` | 9 |
| `setns` | 1 (+9 `Setns`) |
| `pivot_root` | 2 |
| `zygote`, `system_server` | 5 / 4 |
| `gfxstream` | 4 |
| `magisk` | 12 |

`libandvm_guest_init.so` (13 MB) — the guest's init — contains:

| String | Occurrences |
|---|---|
| `zygote` | 127 |
| `system_server` | 71 |
| `gfxstream` | 16 |
| `hwbinder` | 5 |
| `/dev/binder` | 2 |
| `KernelSu` | 5 |
| `/system/bin/su` | 3 |
| `unshare` / `setns` | 1 / 3 |

Read together: AndVM **pivots into an EROFS guest image inside a mount
namespace, then starts the guest's `init` → `zygote` → `system_server`**, and
shares the host's binder devices. That is a container on the host kernel. It is
the same architectural family as OneOS, not a virtual machine in the
hypervisor sense.

### 4.4 The guest filesystem is EROFS

The APK carries a complete in-process EROFS toolchain — `mkfs_erofs`,
`fsck_erofs`, `dump_erofs`, `erofs_reader`, `erofs_metadata`,
`erofs_selinux_manifest`, `erofs_tar` — plus `libandvm_compatibility_seed_erofs.so`
at **91 MB**, which is a seed image. There is also an ext4 reader and a
10.9 MB `andvm-ext4-reader-source.tar` (one of the few pieces of source shipped,
as an asset, for a GPL-covered component).

### 4.5 Per-API compatibility shims

The most interesting part for anyone studying this design is how it handles
guests of different Android versions:

| Shim family | Files |
|---|---|
| Android 10 | `libandvm_a10_liblog`, `a10_mapper3`, `a10_mapper_sphal_compat`, `a10_dlopen_probe`, plus `assets/guest/android-10/native/libandvm_a10_{vulkan,gles1,gles2,opengl_codec_common}_enc.bin` |
| Android 16 | `libandvm_a16_libbinder`, `a16_libbinder_ndk`, `a16_libnativewindow`, `a16_libsync`, `a16_libui`, `a16_libvndksupport`, `a16_libapexsupport` |
| Version-agnostic | `linker_namespace_compat`, `classpath_deriver`, `apexsupport_compat`, `libcxx_hash_compat`, `package_native_compat`, `graphics_compat`, `legacy_graphics_compat` |
| HAL bridges | audio HIDL 4.0 / 6.0 / a13, camera a12 & 29, composer a12, keymaster 4.1 & 29, keymint v4, radio a12/29/30, health a12, gralloc a10, sdcard fuse 29, av-services 29 & 30 |

**`assets/guest/android-10/native/*` proves Android 10 guests are an explicit
supported target** — the encoders for that guest version are shipped as data.

### 4.6 Permissions

No privileged permission is declared (Android has none for root; root would be
a `su` binary, and `/system/bin/su` appears only inside the guest's init).
Declared: `MANAGE_EXTERNAL_STORAGE`, `SYSTEM_ALERT_WINDOW`, `INTERNET`,
`ACCESS_LOCAL_NETWORK`, seven `FOREGROUND_SERVICE_*` types, Bluetooth,
location, `READ_PHONE_STATE`, `RECORD_AUDIO`, `CAMERA`,
`POST_NOTIFICATIONS`, `VIBRATE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`,
`INSTALL_SHORTCUT`.

### 4.7 It ships its own probe

`assets/andvm-compatibility-probe.apk` (2.7 MB) — the project ships a
compatibility probe inside the app, the same idea as the diagnostic in this
repository. Worth noting as a design decision to learn from.

---

## 5. The project's own statements

From the official site (andvm.cn), translated:

> "Android generic-kernel GSI virtual machine … from Android 10 to 17"
> "**The current app requires an Android 10 or later ARM64 phone**"
> "No partition is flashed and the bootloader is not involved; after
> installation it is an ordinary app, inside which a complete GSI runs."
> Guest root: Magisk can be flashed **inside** the guest; OTA via a Recovery UI;
> ADB over `adb connect`; snapshots that keep the running state; nine device
> capabilities that can each be set to host-real, virtual, or off.

Third-party reviews repeat "no root, no bootloader unlock" and list real
complaints: stutter even on the lightest image, LSPosed/Vector modules crashing,
memory not returned after a VM is closed (issue #18), ~4 GB not freed on delete,
install failures on specific devices (#19), cold-start timeouts (#24).

One review states Android 11+ as the floor; the official page says Android 10+.
The APK's `minSdkVersion 29` matches the official page. Treat the Android 11
claim as wrong until someone demonstrates otherwise.

**Security note, attributed, not verified by me:** issue #28 alleges that AndVM
can execute arbitrary shell commands pushed from its server. It is an
unconfirmed user report. It is worth knowing before granting the app anything.

---

## 6. What cannot be determined

| Item | Why |
|---|---|
| Build scripts, Gradle config, dependencies | not published |
| Whether the guest shares the host `servicemanager` or starts its own | only observable at runtime on a device |
| How mount namespaces are obtained **without root** | the code is obfuscated native; the changelog mentions foreground-service limits, not root. Likely unprivileged user namespaces where the kernel allows — unproven |
| Guest RAM footprint | needs measurement on a device |
| Which guest images actually boot on which hosts | the project's own issue tracker is the only evidence |

---

## 7. Bottom line

AndVM is a **real, shipping, container-based Android runtime** for ARM64
Android 10+ phones. It is not open source, it publishes no build system, and it
declares no license. Its architecture can be established from the binary with
high confidence; its implementation details cannot be established at all.
