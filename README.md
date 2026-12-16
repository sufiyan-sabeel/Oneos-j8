# OneOS → Galaxy J8 (SM-J810G): compatibility audit, port assessment, and a diagnostic APK

[![Build OneOS J8 Diagnostic APK](https://github.com/sufiyan-sabeel/Oneos-j8/actions/workflows/build.yml/badge.svg)](https://github.com/sufiyan-sabeel/Oneos-j8/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/sufiyan-sabeel/Oneos-j8?label=release)](https://github.com/sufiyan-sabeel/Oneos-j8/releases/latest)

## Download (v0.3.0)

**[OneOS-J8-Diagnostic-debug.apk](https://github.com/sufiyan-sabeel/Oneos-j8/releases/latest/download/OneOS-J8-Diagnostic-debug.apk)** ·
[SHA-256](https://github.com/sufiyan-sabeel/Oneos-j8/releases/latest/download/SHA256SUMS.txt) ·
[build report](https://github.com/sufiyan-sabeel/Oneos-j8/releases/latest/download/BUILD_REPORT.md)

A read-only device check. It is **not** OneOS and does not run, boot, download
or simulate any guest system. Built by CI, signed, and installable on Android 10
(`minSdk 29`). See `docs/APK_RELEASE_NOTES.md`.

```sh
adb install -r OneOS-J8-Diagnostic-debug.apk
```

This package is the Phase 1–10 output of the brief: an audit of the upstream
OneOS runtime, a hardware and software audit of the Galaxy J8, a gap analysis,
a device-profile scaffold, a read-only diagnostic, tests, and a verdict.

**Verdict: a genuine OneOS port to the Galaxy J8 is not technically feasible.**
Not "hard", not "needs more testing" — infeasible with the current architecture,
for four independent structural reasons. The full reasoning is in
`docs/COMPATIBILITY_MATRIX.md`; the short version is at the bottom of this file.

No fake compatibility was produced. No APK was built that cannot run. No test
result was invented: `docs/TEST_REPORT.md` lists exactly what ran and what did
not, and no physical-device test was performed because no device was attached.

---

## Read in this order

### Part 1 — the OneOS port assessment

| File | What it answers |
|---|---|
| `docs/UPSTREAM_AUDIT.md` | What OneOS actually is, how it boots a second Android, and every gate it enforces (with file:line) |
| `docs/J8_DEVICE_COMPATIBILITY.md` | The phone's real configuration, marked verified / assumed / unknown |
| `docs/COMPATIBILITY_MATRIX.md` | Every incompatibility, its risk, whether adaptation is possible, and the test that would prove a fix |
| `docs/PORTING_ROADMAP.md` | What can be done, in order — and where the wall is |
| `docs/BUILD_INSTRUCTIONS.md` | Exact toolchain, and which outputs cannot be built here |
| `docs/TEST_REPORT.md` | What was executed, what was not, and what the passing checks do not prove |

### Part 2 — independent runtime research

| File | What it answers |
|---|---|
| `docs/INDEPENDENT_RUNTIME_RESEARCH.md` | Every approach that exists (container, VM, app isolation, PRoot, multi-user), scored against the J8 |
| `docs/ANDROID_GUEST_COMPATIBILITY.md` | Which guest images exist for this architecture, and which kind each path needs |
| `docs/J8_RUNTIME_ARCHITECTURE.md` | Four candidate architectures, and the one kernel fact that decides between them |
| `docs/MEMORY_BUDGET.md` | 4 GB against one framework and two, with the model that produced the numbers |
| `docs/ROOT_REQUIREMENTS.md` | What root buys, what it does not, and the risk on this specific phone |
| `docs/FINAL_FEASIBILITY.md` | The recommendation, the corrected claim, and the step-by-step path |

### Part 4 — ARM32 virtual environment research

| File | What it answers |
|---|---|
| `docs/TECHNOLOGY_RESEARCH.md` | QEMU, namespaces, PRoot, LXC, container projects and ARM32 images, each scored against the measured device |
| `docs/ARM32_COMPATIBILITY.md` | What a 32-bit userspace means, and what the native probe measures |
| `docs/ANDROID_GUEST_IMAGES.md` | Which images exist, and why none fits in 2.09 GB |
| `docs/ROOTLESS_VS_ROOTED.md` | What root would and would not buy on this phone |
| `docs/RESOURCE_BUDGET.md` | The measured memory and storage budget |
| `docs/TEST_RESULTS.md` | What was run, what was not, and on what |

### Part 3 — AndVM audit

| File | What it answers |
|---|---|
| `docs/ANDVM_SOURCE_AUDIT.md` | What is actually in the AndVM repository (nothing) and what its 181 MB APK proves about its architecture |
| `docs/J8_COMPATIBILITY.md` | Why AndVM cannot be installed on the J8, and what would still block it if it could |
| `docs/ANDVM_VS_ONEOS.md` | Container vs container: how the two designs differ, and what is worth learning from each |
| `docs/BUILD_AND_DEPENDENCIES.md` | Why no AndVM APK can be built in CI — no source, and no license |

### The Android app

| File | What it answers |
|---|---|
| `docs/APK_BUILD.md` | Toolchain, why there is no NDK or wrapper, how CI builds and verifies |
| `docs/APK_RELEASE_NOTES.md` | What the app is and is not, install steps, known limitations |
| `app/` | The diagnostic module: 14 gates, report export, no dependencies |

### Code and checks

| Path | What it is |
|---|---|
| `devices/samsung/j8/` | The device profile, probe, native check, tests |
| `tools/j8_gates.py` | Executable gate table |
| `tools/apk_vs_j8.py` | Would this APK install on the J8? (the rule that rejects arm64-only packages) |
| `app/src/main/cpp/j8probe.c` | The native capability probe: real syscalls, real errno |
| `tools/mem_budget.py` | Executable memory model |

## Run it

```sh
# build the diagnostic APK (needs JDK 21 + Android SDK 34)
gradle :app:assembleDebug

sh devices/samsung/j8/verify.sh          # all host-side checks, no phone needed
python3 tools/j8_gates.py                # the gate table and the verdict
python3 tools/mem_budget.py              # the memory model
python3 tools/apk_vs_j8.py app-debug.apk # would this APK install on the J8?

# on the phone, unrooted and read-only:
adb shell sh devices/samsung/j8/probes/j8_probe.sh > j8-probe.txt
```

## The verdict in six lines

**Part 1 — porting OneOS.** OneOS requires a host that is:

1. **Android 16 or 17** — `oneos_root.sh:1912` refuses any other SDK, and every
   guest image is SDK 36/37. The J8 is Android 10 (SDK 29).
2. **64-bit userspace**, with `/system/lib64` and `app_process64` — the guest
   staging binds host 64-bit libraries and `zygote_exec` execs `app_process64`.
   The J8 is a 32-bit-only userspace (`arm_binder64`).

Neither can be fixed by a device profile, a configuration flag, or a small
patch. Both would require authoring a **second image family** — 32-bit,
API 29 — which does not exist publicly or upstream, and then re-deriving every
patched framework jar, the installd ABI table and ~35 overlays against it. That
is a project the size of OneOS, with no upstream support.

**What the phone can actually do:** run a community Android 10/11 ROM
(LineageOS 17.1/18.1 device trees for `j8y18lte` exist). That is a flashed ROM,
not a container, and it needs an unlocked bootloader — but it is real, and it
works. See `docs/PORTING_ROADMAP.md` §D.

**Part 2 — an independent runtime.** The port verdict does not close the
question, so the second half of this package asks it again without assuming
OneOS's design. The answer is sharper:

> A guest Android framework cannot start on this phone because the kernel
> provides **one binder context** and a second `servicemanager` cannot register
> one. binderfs, which fixes that, is a Linux 5.0 feature; this phone runs
> kernel 3.18. That single fact blocks every container approach — the same wall
> Anbox, Waydroid and redroid all hit.

**A second Android on this phone is still possible** — as a flashed ROM. A
`arm32_binder64` Android 10 image matching this device's exact architecture
class is published and downloadable. See `docs/FINAL_FEASIBILITY.md` §4 for the
step-by-step path, and §3 for a claim in the first report that this research
corrected.

## Device safety

The phone is stock and unrooted and stays that way. Nothing in this package
roots it, unlocks it, flashes it, writes a partition, modifies a boot image, or
deletes user data. The probe is read-only by construction and by test. Every
step that would need privilege is documented and left for you to approve.

## The Android app

`app/` is a read-only diagnostic for the J8 that reports the same 14 gates as
`tools/j8_gates.py`, in a UI, with TXT and HTML reports you can export or share.
Every gate explains itself; the ARM, binder and kernel diagnostics have their own
screen; and the four states (VERIFIED / CAUTION / BLOCKED / UNKNOWN) are counted
and defined on the dashboard.

`CHANGELOG.md` lists what each release added.

It is **not** OneOS and does not run, boot, download or simulate any guest
system. CI builds it, verifies its signature, package id, `minSdk`, `targetSdk`
and architecture, installs it on an API 29 emulator, and publishes it as a
workflow artifact (and as a Release on a `v*` tag) with SHA-256 checksums.

`scripts/check_gate_parity.py` fails the build if the app and the command-line
evaluator ever disagree about which gates exist.
