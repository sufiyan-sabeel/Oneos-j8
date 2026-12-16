# Final feasibility — a virtual Android on the Galaxy J8

This document now covers **three** candidate runtimes, assessed in the order
they were investigated:

| Part | Candidate | Verdict |
|---|---|---|
| 1 | **OneOS** — port the existing container runtime | not portable (SDK 36/37, arm64 only) |
| 2 | **An independent container runtime** built for this device | blocked by the kernel's single binder context |
| 3 | **AndVM** — a shipping container runtime for ARM64 phones | **cannot be installed** (arm64 only) |

The short version of all three is in §8. Parts 1–2 are unchanged from the
earlier analysis; Part 3 is new.

---

## The answer (parts 1–2)

**An independent Android guest runtime running beside One UI on the Galaxy J8 is
not feasible.** The blocker is not OneOS, not the app, not memory, and not the
32-bit userspace. It is that the kernel provides **one binder context**, and
every Android framework needs to own one.

**A second Android on this phone is feasible** — as a flashed ROM, not a guest.
A matching image class exists publicly for exactly this device's architecture.

Those are two different products. The first is what was asked for. The second is
what the hardware allows. This document says both, plainly.

---

## 1. Why the guest runtime cannot exist here

Android's framework cannot start without a `servicemanager` that owns handle 0
of a binder context. The host already owns it:

> "there can only be a single service manager ... once a service manager has
> grabbed hold of binder devices they cannot be (easily) reused by a second
> service manager." — Christian Brauner, binderfs author [cite:467ef19c]

The fix, binderfs, is a **Linux 5.0** feature [cite:467ef19c],[cite:f2ec677a].
The J8 runs **kernel 3.18.124**. The only alternative is compiling the kernel
with extra binder devices, which means a custom kernel and a flash — outside the
brief's rules and destructive to Knox [cite:f098d21f].

This is the same wall Anbox, Waydroid and redroid all hit. It is not a
limitation of any one project.

**Consequence:** no container-style runtime, however cleverly written, can boot
an Android framework on this phone without a kernel change.

---

## 2. What the four paths actually deliver

| Path | Second Android framework | Native speed | One UI kept | Root/kernel cost | Verdict |
|---|---|---|---|---|---|
| A. Container beside One UI | intended yes | yes | yes | root **+ kernel change** | **blocked** |
| B. Full VM (QEMU/TCG) | yes | **5–15 %** | yes | root, no kernel change | possible, unusable |
| C. App isolation / Secure Folder | **no** | yes | yes | none | works, but is not a runtime |
| D. Flashed community ROM | yes (the only one) | yes | **no** | unlock only | **recommended** |

Detail: `J8_RUNTIME_ARCHITECTURE.md` for A–D, `MEMORY_BUDGET.md` for why memory
is secondary, `ROOT_REQUIREMENTS.md` for what root does and does not buy.

---

## 3. The correction I owe you

The first report in this package said:

> "Public Android 10 GSIs are arm64-only; 32-bit GSIs stop at Android 9."

**That was wrong.** phhusson's `treble_experimentations` publishes Android 10
images for `arm` and `arm32_binder64` — the J8's exact class — including A-only
builds [cite:3d056513],[cite:e185ab53], and AOSP's own GSI target list includes
`gsi_arm` [cite:93aee7f9].

The corrected statement: **a matching image exists and is downloadable.** What
does not exist is a *container* rootfs for it, and the binder analysis above
would stop that even if one did.

The correction does not change the conclusion. It changes the recommendation
from "nothing can be done" to "path D is real, and here is exactly which image
to look for."

---

## 4. Recommended implementation path

### Step 1 — measure, change nothing (30 minutes)

```sh
adb shell sh devices/samsung/j8/probes/j8_probe.sh > j8-probe.txt
```

Read three things: `ro.product.cpu.abilist64` (expect empty),
`ro.build.version.sdk` (expect 29), `data.available_kb`. If `abilist64` is
**not** empty, the entire analysis here is wrong for your unit and must be redone
before anything else — that single property flips the picture.

Also confirm the SAR layout, because it decides which image variant to use:

```sh
adb shell getprop ro.build.system_root_image
```

### Step 2 — decide whether One UI may be replaced

This is the only real decision. Flashing costs you One UI and Knox (Secure
Folder, Samsung Pay, some banking apps) permanently. If that is unacceptable,
stop at Step 1 and use Secure Folder for a second app environment.

### Step 3 — back up the stock firmware first

Download the exact `SM-J810G` firmware for your CSC **before** unlocking. You
cannot re-download it reliably later, and it is your only road back.

### Step 4 — unlock, install a recovery, flash the matching image

Target class: **`arm32_binder64`**, Android 10, **A-only**, and — because the J8
launched on Android 8.0 and is non-system-as-root — the legacy `ab`-named
variant:

```
system-quack-arm32_binder64-ab-vanilla.img.xz
```

Verify against your own `ro.build.system_root_image` rather than trusting this
line. Keep the vendor partition: the GSI replaces `/system` only, and the J8's
vendor image is what makes the hardware work.

### Step 5 — test in this order

1. Boots to the launcher.
2. Wi-Fi associates.
3. Mobile data and calls.
4. Camera.
5. Thermal behaviour under load.

If it fails at 1, re-flash stock; do not start debugging on a device you cannot
boot.

---

## 5. What I would not build, and why

- **A QEMU/TCG Android VM.** It would take weeks and deliver a phone that boots
  in tens of minutes. Reporting it as "working" would be technically true and
  practically dishonest.
- **A userspace binder virtualiser** (`ptrace` interception of the binder
  driver). Research-grade, and it would have to survive tens of thousands of
  transactions per second from `system_server` on a Cortex-A53.
- **An "OneOS for J8" fork.** The gates are correct; removing them to make the
  app say "compatible" is exactly the failure mode the brief forbids.

---

## 6. Confidence and what would change the answer

| Claim | Confidence | Basis |
|---|---|---|
| Kernel 3.18 has no binderfs | high | binderfs is Linux 5.0+ [cite:467ef19c] |
| One binder context blocks a second servicemanager | high | driver design, stated by the binderfs author [cite:467ef19c] |
| A matching Android 10 image exists | high | release asset list [cite:e185ab53] |
| A GSI would boot on this specific unit | **medium** | GSI class matches; vendor-level compatibility and SAR layout must be verified per unit |
| TCG would be too slow to be useful | medium-high | general TCG performance; not measured on this SoC |
| Memory is secondary, not decisive | medium | model in `MEMORY_BUDGET.md`, ±25 % |

**What would change the conclusion:** a `/dev/binderfs` or additional
`/dev/binder*` device on the device (the probe checks this), or evidence that
`abilist64` is populated on your unit. Either would reopen the container family
and should be investigated before anything else.

---

## 7. Bottom line

The honest recommendation is not "it can't be done". It is:

> The container approach cannot be done on this kernel, for a reason that has
> nothing to do with effort. If you want a second Android on this phone, flash
> a matching `arm32_binder64` Android 10 image and accept the loss of One UI and
> Knox. If you want to keep One UI, Secure Folder already gives you the
> isolation that a container would, without pretending to be a second system.

No device modification was performed, attempted, or recommended without an
explicit decision from you first.

---

# Part 3 — AndVM

Audited 2026-12-16 against `AndVM-Dev/AndVM` and its published 0.0.11 BETA APK.
Full detail: `ANDVM_SOURCE_AUDIT.md`, `J8_COMPATIBILITY.md`, `ANDVM_VS_ONEOS.md`,
`BUILD_AND_DEPENDENCIES.md`.

## 8.1 What AndVM is

A real, shipping, **container-based** Android runtime for **ARM64 Android 10+**
phones. The repository has no source — one 8-byte README — but the 181 MB APK is
public and can be read, and it settles the architecture:

- `libandvm_sc.so` (42 MB) does `unshare`, `setns`, `pivot_root` and mount
  namespaces, against **EROFS** images (585 `erofs` strings);
- `libandvm_guest_init.so` starts the guest's `zygote` → `system_server` and
  references `/dev/binder`, `hwbinder`, `KernelSu`, `/system/bin/su`;
- there is **no QEMU, KVM, crosvm or guest kernel** anywhere in the package;
- graphics are gfxstream + ANGLE + ranchu composer, in process;
- per-API shim libraries (`a10`, `a16`, HIDL packages for 29/30/a12/a13) let one
  app host guests from Android 10 to 17.

It is the same architectural family as OneOS — a container on the host kernel —
executed with considerably more compatibility engineering.

## 8.2 Can it run on the J8?

**No. It cannot even be installed.**

The APK declares `native-code: 'arm64-v8a'` and nothing else — 102 native
libraries, no `armeabi-v7a`. The J8's `ro.product.cpu.abilist` is
`armeabi-v7a,armeabi`. Android refuses such an install with
`INSTALL_FAILED_NO_MATCHING_ABIS`.

The project says the same thing independently: its site states the app "requires
an Android 10 or later **ARM64** phone", and its own issue #27 — a user asking
for 32-bit support — sits **open with no maintainer reply**.

Note what does *not* block it: `minSdkVersion` is **29**, so the Android version
is fine, and the APK ships Android 10 guest encoders, so an Android 10 guest is a
supported target. AndVM is the only candidate of the three that would have run
this phone's own Android version as a guest. It fails on the CPU architecture
alone — the one thing that cannot be shimmed from outside the app.

## 8.3 Can a legitimate APK be built in GitHub Actions?

**No**, for two independent reasons:

1. **No source.** One commit, one README, no build system. There is nothing to
   build. A workflow would have no input.
2. **No license.** Neither `AndVM-Dev/AndVM` nor `AndVM-Dev/ROM` declares one, so
   all rights are reserved by default. Re-hosting, repackaging or re-signing the
   official APK is redistribution without a grant — not a build, and not
   permitted.

What *is* legitimate, and already working in this repository: building our own
diagnostic APK in CI (`build-j8-apk.yml`), and verifying any APK you supply with
`scripts/verify_apk.sh`. That script reports the exact facts that decide
AndVM's compatibility — package, `minSdk`, `targetSdk`, ABI set — for any file
you point it at.

## 8.4 The one thing worth taking from AndVM

Not code — nothing may be copied from it. The **idea**: a compatibility layer of
per-API shims (`a10`, `a16`, HIDL packages per API level) is how you host a guest
whose Android version differs from the host's. OneOS refuses that situation
outright (host SDK must equal guest SDK); AndVM engineers around it. For any
future 32-bit work on this phone, that is the pattern to study, and
`ANDVM_VS_ONEOS.md` §6 lists the rest.

---

# 9. All three, in one table

| | OneOS | Independent container | AndVM |
|---|---|---|---|
| Ships source | yes, licensed | n/a (would be ours) | **no, unlicensed** |
| `minSdk` | 31 | — | **29** |
| Installs on the J8 | no | — | **no** (`NO_MATCHING_ABIS`) |
| Host ABI needed | arm64 | arm64 | arm64 |
| Guest Android 10 | no | would need building | **yes** |
| Root on host | required | required | **not required** |
| Binder context on kernel 3.18 | one | one | one |
| Can run a guest on the J8 | **no** | **no** | **no** |
| Buildable in CI | yes (upstream) | n/a | **no** |

Three projects, three different first walls, one shared root cause: **this phone
has a 32-bit Android userspace and a 2015 kernel**, and every container design
in this space assumes a 64-bit userspace and a kernel with more than one binder
context.

# 10. What is still true, and what to do

1. **No container runtime — OneOS, AndVM, or one we write — can run on this
   phone as it stands.** Not for lack of effort; for lack of a 64-bit userspace
   and a second binder context.
2. **A second Android is still possible**, as a flashed `arm32_binder64` Android
   10 image. That is the only path with a working artifact behind it
   (`ANDROID_GUEST_COMPATIBILITY.md` §2).
3. **You can measure all of this on the phone today**, with the diagnostic APK
   this repository builds: `minSdk 29`, read-only, no root, no permissions.
4. **The CI pipeline works and is reproducible.** It builds, signs, verifies and
   publishes our APK with checksums, and it refuses to pretend an unsigned file
   is signed.

Nothing in this audit modified the phone, and no compatibility was claimed
without a check behind it. Where a check needs the device, it says so.

---

# Part 4 — the ARM32 mission, with the device measured

The earlier parts assessed OneOS, an independent container runtime, and AndVM
against the device's documented configuration. The diagnostic has now been run on
the phone, so this part starts from measured numbers:

| Measured | Value |
|---|---|
| Android / API | 10 / 29 |
| Userspace | ARM32 (`armeabi-v7a`), no 64-bit |
| Kernel | 3.18.124 |
| RAM | 3.46 GB total, **1.01 GB free** |
| Storage | **2.09 GB free** |
| Root | **none** |

## 11. The answer

**A genuine Android guest environment cannot be built for this device.** Not
"would be slow", not "needs more testing": it cannot be built, for four
independent reasons, and the measured numbers make three of them concrete.

| # | Blocker | Measured evidence | Fixable by software? |
|---|---|---|---|
| 1 | One binder context | 3 nodes, no binderfs, kernel 3.18 (binderfs is Linux 5.0+) | No — kernel feature |
| 2 | No root | no root manager installed | Only by unlocking (wipes, trips Knox) |
| 3 | 2.09 GB free storage | `StatFs` on `/data` | Only by freeing space, and not to 3.9 GB |
| 4 | 1.01 GB free RAM | `MemoryInfo.availMem` | Partly, by freezing One UI |

Blocker 1 is the one that cannot be worked around at all. It is the same wall
Anbox, Waydroid, redroid, OneOS and AndVM all hit — which is why every one of
them requires binderfs or a kernel with extra binder devices.

## 12. The closest technically valid alternative

**A rootless ARM32 Linux userland via PRoot.** It runs on this exact device,
today, with no root, no unlock and no flash:

| Requirement | PRoot Linux | Device |
|---|---|---|
| Architecture | ARM32 | ✓ |
| Storage | 100–500 MB | ✓ (2.09 GB) |
| RAM | 50–300 MB | ✓ (1.01 GB) |
| Root | none | ✓ (none) |
| Kernel feature | `ptrace` only | ✓ |

It is a genuine execution environment at native speed. It is **not** an Android
guest, and this document does not call it one. What it gives you is a real Linux
userland — a shell, a package manager, compilers, servers — on a phone that
cannot host a second Android.

For an actual second Android, the only path is flashing an `arm32_binder64`
Android 10 image, which replaces One UI and requires unlocking. That is a
decision for the device owner, not something this project does.

## 13. What was built

| Deliverable | State |
|---|---|
| Eight research and architecture documents | done |
| Native ARM32 capability probe (`libj8probe.so`, armeabi-v7a + arm64-v8a) | done, compiled for both ABIs |
| Guest environment manager with a measured precondition pipeline | done — no fake boot |
| Diagnostic app 0.3.0 with all 0.2.0 functionality preserved | done |
| CI: NDK ARM32 build, tests, manifest and signature verification, checksums, release | done |
| A working Android guest | **not built, and not buildable here** |

## 14. Confidence

| Claim | Confidence | Basis |
|---|---|---|
| No container runtime can start a guest here | **high** | kernel 3.18 has no binderfs; measured |
| No guest image fits in 2.09 GB | **high** | measured free space vs published image sizes |
| Rootless PRoot Linux works here | **high** | it needs nothing the device lacks |
| A flashed ARM32 GSI would boot | medium | the image class matches; not attempted, out of scope |
| A 32-bit container image would be usable if one existed | **low** | it would still hit binder, root and storage |

## 15. Bottom line

The mission asked for a genuine ARM32 Android virtual environment with stock
firmware preservation as the priority. Those two requirements are in direct
conflict on this hardware, and the conflict is not a matter of effort:

- preserving stock firmware means no root and no kernel change;
- without root and a second binder context, no Android framework can start.

What can be delivered honestly is a measured, rootless ARM32 **Linux**
environment, plus a diagnostic that tells the truth about why the Android version
of that idea is not available. That is what this repository contains, and it is
what the app reports on the device.

