# Compatibility matrix — OneOS ⇄ Galaxy J8 (SM-J810G)

Legend: **BLOCK** = the runtime cannot proceed; **WARN** = proceeds but is
expected to fail or misbehave; **OK** = no adaptation needed; **UNKNOWN** = needs
a measurement from the phone.

Verdict column: can this be fixed by *adaptation* (device config, small patch)
or does it need *redesign* (new subsystem)?

---

## 1. Hard gates

| # | Area | Upstream requirement | J8 | Verdict | Risk | Adaptation possible? | Test that would prove a fix |
|---|---|---|---|---|---|---|---|
| 1 | Host Android SDK | Host SDK must equal guest image SDK; images are 36/37, `IMAGE_SDK=37` (`oneos_root.sh:140,1912`) | 29 | **BLOCK** | Fatal | Only by building an API 29 guest image family and a 29 patch set — **redesign** | Stage an API 29 image, launch, reach the guest home screen |
| 2 | App install floor | `minSdk = 31` (`app/build.gradle.kts:514`) | 29 | **BLOCK** | Fatal | Lower `minSdk` to 29 and remove every API 31+ call — **medium patch**, but pointless while gate 1 stands | `adb install` of a `minSdk 29` build succeeds and the app opens |
| 3 | Host userspace bitness | arm64 guest required; `no guest gets a 32-bit zygote` (`guest_props.sh:2327`) | 32-bit only | **BLOCK** | Fatal | Needs a 32-bit guest family + 32-bit `zygote_exec` + 32-bit `servicemanager` path — **redesign** | A 32-bit guest `system_server` boots and `pm list packages` answers |
| 4 | Native helpers | aarch64-only static binaries (`switcher/native/build.sh`) | no arm64 userspace | **BLOCK** | Fatal | Rebuild all helpers for `armv7a-linux-androideabi29` — **large patch**, and `zygote_exec` must exec `app_process32` | Each helper runs `--help`/no-arg on the device |
| 5 | `/system/lib64` binds | `guest_prepare.sh` copies host `lib64` libs into the guest (IMS, codecs, AI delegates) | directory absent | **BLOCK** | Fatal | Guest must not need host 64-bit libs at all — **redesign** of the Samsung IMS/codec bridges | `guest_prepare.sh` completes with no `lib64` reference |
| 6 | Guest image | ext4, arm64, ~10.2 GB, SDK 36/37 | no container rootfs for API 29 (a *flashed* `arm32_binder64` API 29 image does exist — `ANDROID_GUEST_COMPATIBILITY.md` §2) | **BLOCK** | Fatal | Author an API 29 armv7 container image family — **redesign** | Image inspected and accepted by `GuestImageInspector` |
| 7 | installd ABI | `IInstalld` table derived from host `services.jar`, remapped by `guest_installd_abi.py` (`ALLOWED` set built for 36/37) | API 29 `IInstalld` has a different transaction set and signatures | **BLOCK** | High | New `ALLOWED` set + new table generator for API 29 — **large patch** | `HostInstalldTable` derives a table whose `destroyUserData`/`createAppData` match, and app install inside the guest succeeds |
| 8 | Vendor compatibility matrix | guest must ship `compatibility_matrix.<host ro.vendor.api_level>.xml` | API 29 (or property absent) | **BLOCK** | High | Image-side change — **redesign** | Guest boot does not fail VINTF checks |

## 2. Conditional gates

| # | Area | Upstream requirement | J8 | Verdict | Risk | Notes |
|---|---|---|---|---|---|---|
| 9 | Free `/data` | ≥ 11 811 160 064 bytes (`oneos_root.sh:1953`) | 64 GB SKU, usable after cleanup | **OK / WARN** | Medium | Feasible but leaves little headroom for guest app data |
| 10 | RAM | guest `system_server` + zygote + apps; upstream already strips preload features under 8 GB (`guest_prepare.sh:5127-5154`) | 4 GB total | **WARN** | High | Expect LMK kills, thermal throttling. No measurement exists for 4 GB; do not promise smooth performance |
| 11 | Kernel features | `pivot_root`, mount namespaces, loop ext4, permissive SELinux | kernel 3.18.124 has all of them | **OK** | Low | binderfs absent, which upstream already tolerates |
| 12 | CPU features | ColorOS images WARN without SVE2/SME (`Cpu.kt:155`) | Cortex-A53: neither | **BLOCK for ColorOS only** | — | Other image families unaffected |
| 13 | Root manager | KernelSU / Magisk / APatch + busybox + resetprop (`compat-safety-logs.md` §1.4) | none on stock | **UNKNOWN** | High | Magisk still supports API 29; KernelSU's official support starts at GKI 5.10, so on kernel 3.18 it would need a hand-ported kernel patch |
| 14 | Samsung vendor services | `guest_start.sh` restarts/expects One UI 8–9 service names (`vendor.qti.hardware.display.composer`, SESL9 components, One UI 9 overlay targets) | One UI 2.0 service set | **BLOCK** | High | Guest assumes a much newer vendor stack; the overlays and HAL bridges have no API 29 equivalent |
| 15 | Overlays / RRO | ~35 overlays target One UI 8/9 resources and SESL9 | One UI 2.0 resource names differ | **WARN** | Medium | Overlays would need re-authoring per target package |

## 3. Non-issues (checked, not blockers)

| Area | Finding |
|---|---|
| `binderfs` | `guest_prepare.sh:430-432` mounts it with `\|\| true` and falls back to `/dev/binder`. Absent on kernel 3.18 is tolerated. |
| `oneos_bpf_ringbuf` | Needs BPF ring buffers (Linux 5.8+), but is only used on the `oneui95-on-oneui8` tester path (`guest_prepare.sh:10706-10766`), not on the core path. |
| Bootloader lock | OneOS does not unlock or flash. `ro.boot.flash.locked=1` is fine for the container approach. |
| `/data` filesystem | J8 `/data` is ext4/f2fs; the guest image is a separate ext4 file, so the host fs type does not matter. |

---

## 4. Verdict

**Four independent fatal gates (1, 3, 5, 6) cannot be lifted by device
configuration.** They are properties of the architecture, not of a device
profile:

- the host must be Android 16/17 (gates 1, 6);
- the host must have a 64-bit userspace with `/system/lib64` (gates 3, 4, 5).

The Galaxy J8 is Android 10 with a 32-bit-only userspace. It fails both, twice.

A "OneOS for J8" is therefore not reachable by porting. It would require
authoring a second, 32-bit, API 29 image family — a project the size of OneOS
itself, with no upstream code to build on.

**A genuine port: not technically feasible.** See `PORTING_ROADMAP.md` §4 for
the alternatives that *are* feasible on this hardware.

> **Later finding (independent-runtime research).** A second Android on this
> phone is not impossible — it is impossible *as a container*. The kernel
> provides one binder context, so no second `servicemanager` can start
> (`J8_RUNTIME_ARCHITECTURE.md` §1). A **flashed** `arm32_binder64` Android 10
> image does exist and runs natively (`ANDROID_GUEST_COMPATIBILITY.md` §2).
> Read `FINAL_FEASIBILITY.md` before acting on the verdict above.
