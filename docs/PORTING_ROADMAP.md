# Porting roadmap — OneOS → Galaxy J8 (SM-J810G)

This roadmap is ordered by what unblocks the most work per unit of effort, and it
is honest about where it stops. Read §3 before starting: the plan reaches a
definite wall at Phase C.

---

## Phase A — Audit and measurement (done here)

| Step | Output | State |
|---|---|---|
| A1. Audit upstream architecture and gates | `docs/UPSTREAM_AUDIT.md` | done |
| A2. Establish J8 facts, verified vs assumed | `docs/J8_DEVICE_COMPATIBILITY.md` | done — but no row is measured on the unit |
| A3. Encode the gap analysis | `docs/COMPATIBILITY_MATRIX.md` | done |
| A4. Build the read-only probe | `devices/samsung/j8/probes/j8_probe.sh` | done, syntax-checked, not run on the phone |
| A5. Machine-readable device profile + gate evaluator | `devices/samsung/j8/device.json`, `tools/j8_gates.py` | done, unit-tested on this machine |

**Exit criterion:** every `[ASSUMED]` row in the compatibility doc becomes
`[MEASURED]` by running the probe on the phone.

---

## Phase B — Host-side work that is possible without the phone

These tasks produce real, testable artifacts today. None of them require the
device.

| Step | Work | Why it is worth doing |
|---|---|---|
| B1 | Lower `minSdk` 31 → 29 in a fork of `app-android` and compile against `compileSdk 29` | Proves how much of the app is API 31+ dependent. Expect the SESL9 UI, `StatFs` APIs and the dexlib2 installd reader to need rework. |
| B2 | Rebuild the five native helpers for `armv7a-linux-androideabi29` | Straight mechanical port, except `zygote_exec` (see B3). |
| B3 | Rewrite `zygote_exec` to exec `app_process32` and create the 32-bit zygote socket pair | The one genuinely novel piece of 32-bit work. |
| B4 | Port `HostInstalldTable` to the API 29 `IInstalld` | Needs the API 29 `services.jar` from a stock J8 dump; the transaction set differs from 36/37. |
| B5 | Emulator-only smoke tests of the app on an API 29 armv7 AVD | Gives a repeatable host-side signal without touching the phone. |

**Exit criterion:** a debug APK installs on an API 29 armv7 emulator and the
probe screen renders. This does not mean OneOS runs; it means the app does.

---

## Phase C — The wall

At this point you must produce a **guest system image** that satisfies:

- container: raw ext4 (erofs is BLOCK upstream);
- ABI: armv7 (`armeabi-v7a`), because the host has no 64-bit userspace;
- SDK: 29, exactly equal to the host;
- VINTF: `compatibility_matrix.29.xml` present;
- framework: 32-bit `app_process32`, `zygote`, `system_server`, `servicemanager`
  built for API 29;
- installd: a table the host's `IInstalld` can serve.

No such *container* image exists upstream. A **flashed** image does exist:
`arm32_binder64`, Android 10, A-only, published by phhusson's
treble_experimentations (see `ANDROID_GUEST_COMPATIBILITY.md` §2) — but a GSI
carries `/system` only, with no `/vendor` and no container-friendly layout, so it
cannot be used as a container rootfs. Building one means producing a full
system+vendor+apex tree for `armv7a` at API 29, then re-deriving every patched
jar (`services_patched.jar`, `framework_patched.jar`, telephony, SystemUI)
against it.

And even with such an image, the guest cannot start: the kernel provides a
single binder context, and a second `servicemanager` cannot register. See
`J8_RUNTIME_ARCHITECTURE.md` §1.

Then the guest still has to boot inside a 32-bit host that shares
`servicemanager`, `netd`, `keystore2`, `statsd`, `logd`, `artd` and `installd`
with it — and OneOS's bridge code for those (`bridges.sh`,
`guest_runtime.sh`, `liboneos_sbaidl.so`) is written against One UI 8/9 vendor
interfaces that do not exist in One UI 2.0.

**Estimated size:** comparable to OneOS itself (a multi-month, multi-thousand-line
effort), with no upstream support and no testers. It is a research project, not a
port.

---

## Phase D — What to do instead

These are ordered by effort, and each one actually gets another Android onto
this phone.

### D1. Flash a community Android 10/11 ROM (recommended)

LineageOS 17.1 and 18.1 device trees for `j8y18lte` exist publicly, along with
community kernels. This is a flashed ROM, not a container: it replaces One UI
rather than sitting beside it, and it needs an unlocked bootloader.

- Effort: an afternoon.
- Risk: medium (bootloader unlock wipes the phone; keep a stock firmware copy).
- Result: a real, working second Android — the thing you actually wanted.

### D2. Run Android apps in a container that already supports 32-bit

If the goal is "another Android environment without flashing", a 32-bit-capable
container or virtualisation app is the realistic route. Note the trade-off:
these run a guest userspace with no access to the host's vendor HALs, so camera,
telephony and hardware acceleration are degraded.

### D3. Contribute the audit upstream

The OneOS maintainer already publishes a per-device status page and accepts
"findings" from phones that are too old (`docs/devices.md` shows
"🕓 OneOS needs One UI 8 or newer" rows for exactly this case). Sending the J8
probe report adds a documented data point rather than a fork that cannot boot.

---

## Phase E — If you still want to pursue a 32-bit container

Do it as a **new project** that borrows OneOS's ideas, not its code:

1. Start from the original OneLineage design (`WeWaffles/OneLineage`), which
   targeted a single GSI family and a single host version. It is a much smaller
   surface than OneOS's ten image families.
2. Target exactly one pairing: Android 10 host + Android 10 armv7 guest.
3. Solve the three hard problems first, in this order, each as a spike:
   (a) 32-bit `zygote_exec` + guest `system_server` boot;
   (b) shared `servicemanager` across a 32-bit host and 32-bit guest;
   (c) `installd` bridging for API 29.
   If any spike fails, stop — the rest does not matter.
4. Only then build staging, overlays and the switch UI.

---

## Remaining blockers, in one list

1. Host must be Android 16/17; J8 is Android 10.
2. Host must have a 64-bit userspace with `/system/lib64`; J8 has neither.
3. OneOS's app requires `minSdk 31`.
4. No armv7 Android 10 guest image exists, publicly or upstream.
5. All native helpers are aarch64-only.
6. `installd` ABI tables are built for API 36/37.
7. One UI 2.0 lacks the vendor services the guest bridges expect.
8. 4 GB RAM with a full guest `system_server` is untested and tight.
9. Root manager support on kernel 3.18 is uncertain (Magisk plausible, KernelSU
   would need a hand-ported kernel patch).

Items 1–4 are the ones that decide the outcome. They are not solvable by
configuration.
