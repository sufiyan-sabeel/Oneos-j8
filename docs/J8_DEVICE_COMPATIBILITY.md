# Galaxy J8 (SM-J810G) — device compatibility

Every line below is marked **[VERIFIED]** (public, checkable source — firmware
metadata or the Android/OneOS source tree), **[MEASURED]** (read on the target
phone by the probe in `devices/samsung/j8/probes/`), or **[ASSUMED]** (believed
but not confirmed on this unit).

**Nothing in this document is [MEASURED] yet.** The phone was not connected to
this development environment, so no reading was taken from the unit itself. The
probe is provided so those rows can be filled in; see §6.

---

## 1. Hardware

| Property | Value | Status | Source |
|---|---|---|---|
| Model | SM-J810G | [VERIFIED] | firmware metadata |
| Marketing name | Galaxy J8 (2018) | [VERIFIED] | — |
| Codename | `j8y18lte` | [VERIFIED] | firmware metadata; `ro.product.device` |
| SoC | Qualcomm msm8953 / SDM450 "Snapdragon 450", 14 nm | [VERIFIED] | firmware metadata; LineageOS device tree |
| CPU | 8× Cortex-A53 up to 1.8 GHz | [VERIFIED] | device tree spec sheet |
| GPU | Adreno 506 | [VERIFIED] | device tree spec sheet |
| RAM | 4 GB | [VERIFIED] | spec sheet |
| Storage | 64 GB (SKU-dependent) | [VERIFIED] | spec sheet |
| CPU ISA | ARMv8-A, 64-bit capable core | [VERIFIED] | ARM Cortex-A53 |
| Shipping Android | 8.0 | [VERIFIED] | firmware metadata |

**The CPU being 64-bit capable says nothing about the userspace.** See §3.

---

## 2. Software

| Property | Value | Status | Source |
|---|---|---|---|
| Android version | 10 | [VERIFIED] | firmware metadata |
| API level | 29 | [VERIFIED] | firmware metadata |
| One UI | 2.0 | [VERIFIED] | firmware metadata |
| Build number (reference) | `QP1A.190711.020.J810GDDU3CTG3` | [VERIFIED] | firmware metadata |
| Build fingerprint (reference) | `samsung/j8y18ltex/j8y18lte:10/QP1A.190711.020/J810GDDU3CTG3:user/release-keys` | [ASSUMED] | constructed from the reference build; confirm with `getprop` |
| Kernel | `3.18.124-19072876` | [VERIFIED] | firmware metadata |
| Kernel arch | arm64 (with 32-bit compat) | [ASSUMED] | implied by the Treble ABI class below; confirm with `uname -m` |
| Treble ABI class | `arm_binder64` — 32-bit userspace, 64-bit binder | [VERIFIED] | Treble experimentations wiki, Samsung table |
| App ABI list | `armeabi-v7a,armeabi` (32-bit only) | [VERIFIED] | firmware metadata: "Apps 32-bit only" |
| ABI list 64 | empty | [ASSUMED] | follows from the above; confirm |
| VNDK version | 29 | [ASSUMED] | Android 10 default; confirm `ro.vndk.version` |
| Vendor API level | 29 (`ro.vendor.api_level` may not exist on API 29) | [ASSUMED] | — |
| `ro.soc.model` | probably unset (property introduced later) | [ASSUMED] | — |
| `ro.board.platform` | `msm8953` | [ASSUMED] | — |
| SELinux | enforcing on stock | [ASSUMED] | stock Samsung default |
| Bootloader | locked, verified boot green on stock | [ASSUMED] | — |
| Root | none (stock, unrooted) | [ASSUMED] | stated in the brief; confirm with `adb shell su -c id` |

---

## 3. The bitness question, settled

This is the single most important fact for a OneOS port, so it is stated
separately.

The Galaxy J8 runs **a 64-bit kernel with a 32-bit Android userspace**. It is a
Treble `arm_binder64` device: the binder driver is 64-bit, but every Android
process, every library under `/system/lib`, and `zygote` itself are 32-bit.
There is no `/system/lib64`, no `app_process64`, no `dex2oat64`.

Samsung did this deliberately across its 2018 mid-range line to save RAM on
4 GB devices. It means:

- `ro.product.cpu.abilist` = `armeabi-v7a,armeabi`
- `ro.product.cpu.abilist64` = empty
- every app the phone can run is `armeabi-v7a`

Do **not** infer 64-bit userspace from `uname -m` returning `aarch64`. The
kernel being 64-bit is exactly what `arm_binder64` means. Check
`getprop ro.product.cpu.abilist64` — that is the userspace answer, and it is the
answer that matters.

---

## 4. Capabilities the OneOS runtime needs, against the J8

| Capability | Needed by OneOS | J8 | Status |
|---|---|---|---|
| Root (`su`) | every switching path | none on stock | **absent today** |
| busybox at the root manager's path | `oneos_root.sh:1962` | none | absent today |
| `resetprop` | prop restore on return | none | absent today |
| `/system/lib64` | `guest_prepare.sh` binds host libs into the guest | **does not exist** | **absent** |
| 64-bit zygote/app_process | `zygote_exec` execs `app_process64` | **does not exist** | **absent** |
| Host SDK 36 or 37 | `oneos_root.sh:1912` | 29 | **absent** |
| arm64 guest image | `compat-safety-logs.md` §1.7 | no API 29 arm64 image exists | **absent** |
| `pivot_root` | `guest_start.sh:14` | kernel 3.18 has it | present |
| mount namespaces | `unshare -m`, `nsenter` | kernel 3.18 has them | present |
| loop-mounted ext4 | staging | kernel 3.18 has it | present |
| SELinux permissive toggle | `oneos_switch.sh:1204` | available with root | present |
| `binderfs` | optional (`guest_prepare.sh:430`, `\|\| true`) | absent (Linux 5.0+ feature) | tolerated by upstream |
| SVE2 / SME | ColorOS images only | absent (Cortex-A53) | blocks ColorOS only |
| ≥ 11 GiB free `/data` | `oneos_root.sh:1953` | 64 GB SKU: achievable after cleanup | conditionally present |
| ~2.5–3 GB RAM for the guest | guest `system_server` + zygote + apps | 4 GB total, ~1.8 GB typically free | **high risk** |

---

## 5. What is genuinely feasible on this hardware

Stated plainly, because it decides the whole port:

1. **A 32-bit Android 10 guest on a 32-bit host is a different product from
   OneOS.** OneOS's guest is a 64-bit Android 16/17 userspace that reuses the
   host's 64-bit framework daemons. On the J8 there is no 64-bit framework to
   reuse.
2. **The phone *can* run another Android** — LineageOS 17.1 (Android 10) and
   18.1 (Android 11) device trees for `j8y18lte` exist publicly. That is a
   flashed ROM, not a container, so it is a different approach from OneOS. It
   is, however, the only approach this hardware actually supports.
3. **A container approach on the J8 would have to be rebuilt, not ported**: a
   32-bit `zygote_exec`, a 32-bit guest `servicemanager` path, an API 29
   installd ABI table, and removal of every `lib64`/`app_process64` assumption
   in `guest_prepare.sh` and `guest_start.sh`. That is a new project of the same
   scale as OneOS itself, not a device profile.

---

## 6. How to fill in the [MEASURED] rows

Unrooted, from a computer with `adb`:

```sh
adb shell sh /path/to/j8_probe.sh > j8-probe.txt
```

or push and run it on the phone with Termux:

```sh
sh j8_probe.sh > /sdcard/j8-probe.txt
```

The probe is read-only: it runs only `getprop`, `cat` on `/proc` and `/sys`
files, `df`, `uname`, `id`, `pm list`, `dumpsys` — and writes nothing except its
own stdout. See `devices/samsung/j8/probes/commands.list` for the exact list.

Then fill the table in §2 with the printed values and change each `[ASSUMED]`
to `[MEASURED]`.

---

## 7. Device safety

The phone is stock and unrooted. Nothing in this repository roots it, unlocks
it, flashes it, writes a partition, or deletes user data. The probe is
read-only. Any step that needs privilege is documented and left for you to
approve explicitly.
