# AndVM vs OneOS

Both run a second Android on a phone without flashing. They reach that goal from
opposite directions: OneOS is open source and builds for a fixed set of modern
Samsung hosts; AndVM is closed and builds for "any ARM64 phone on Android 10+".
This compares what is actually verifiable about each.

Sources: the OneOS tree (see `UPSTREAM_AUDIT.md`), the AndVM APK and its release
notes (see `ANDVM_SOURCE_AUDIT.md`).

---

## 1. Side by side

| | OneOS | AndVM |
|---|---|---|
| Source available | **yes** — ~53 MB, 246 Kotlin files, 78 shell scripts, 302 Python files | **no** — 8-byte README, 0 KB repo |
| License | present (`LICENSE`, `NOTICE`, `CREDITS.md`) | **none declared** |
| Distribution | app builds from source; users compile or use releases | **binary APK only**, 181 MB |
| Package | `com.fahadali.oneos` | `com.lerist.andvm` |
| `minSdk` | **31** (Android 12) | **29** (Android 10) |
| `targetSdk` | 36 | 37 |
| Native ABIs | **arm64-v8a only** | **arm64-v8a only** |
| Guest Android versions | **16, 17 only** (`IMAGE_SDK=37`) | **10–17** |
| Guest images | user brings a full ext4 image (system+vendor+apex), ~10.2 GB | project ships/adapts GSIs; EROFS seed image inside the APK |
| Guest filesystem | **ext4 only**; erofs is BLOCK | **EROFS** primary, plus an ext4 reader |
| Root on host | **required** (KernelSU/Magisk/APatch + busybox + resetprop) | **not required**, per the project and reviewers |
| Bootloader | untouched | untouched |
| Switch model | stops One UI's zygote, pivots in, pivots back, reboot to restore props | foreground app with its own window; host keeps running |
| Graphics | host SurfaceFlinger via patched composer | gfxstream + ANGLE + ranchu composer/Vulkan in-process |
| Guest root | guest `OneOS` app + Zygisk modules | Magisk flashed inside the guest via a Recovery UI |
| Device support model | per-device profile tuple (model/codename/SoC/SDK) checked by preflight | "ARM64, Android 10+" plus a ROM adapter |
| Diagnostic | OneOS Probe edition (read-only) | `assets/andvm-compatibility-probe.apk` shipped inside the app |
| Provenance of claims | verifiable — you can read every gate | claims only — the code is obfuscated native |

---

## 2. Architecture: same family, different engineering

Both are **containers**, not hypervisors. Neither bundles QEMU, KVM or a guest
kernel. Both pivot into a guest filesystem, start a guest `init`, then `zygote`,
then `system_server`, and both bridge vendor HALs to the guest.

```
OneOS                                 AndVM
─────────────────────────────         ─────────────────────────────
host kernel (required)                host kernel (required)
  mount ns + pivot_root                 mount ns + pivot_root (unshare/setns)
  ext4 image, ~10.2 GB                  EROFS image + 91 MB seed
  patched framework jars                per-API ABI shims (a10, a16, …)
  host SurfaceFlinger + patches         gfxstream + ANGLE in-process
  installd ABI remapper                 HAL bridges per API level
  setenforce 0 for the session          not evidenced either way
  requires root                         reportedly no root needed
```

### Where they genuinely differ

**1. How they absorb version skew.** This is the most interesting difference.
OneOS solves it by *refusing*: host SDK must equal guest SDK, and only 36/37 are
supported. AndVM solves it by *shimming*: it ships `libandvm_a10_*` and
`libandvm_a16_*` libraries, per-API HIDL packages (`*-hidl-29.zip`,
`*-hidl-30.zip`, `-a12`, `-a13`), `linker_namespace_compat`,
`classpath_deriver` and `apexsupport_compat`, so a guest built for one Android
version can use a host built for another. OneOS chose a narrow supported matrix;
AndVM chose a wide one with a compatibility layer.

For the J8 this matters concretely: AndVM's shim approach is the only one of the
two that could plausibly run an **Android 10** guest, and its APK ships the
Android 10 encoders to prove the intent. OneOS's gates make that impossible by
design.

**2. Root.** OneOS needs it and documents why (mount namespaces, `setenforce`,
prop restore). AndVM reportedly runs without it — which, if true, means it
obtains mount namespaces unprivileged (user namespaces) or does something more
inventive. The obfuscated binary does not settle which. This is the single
biggest technical unknown in this comparison.

**3. Verification model.** OneOS ships a probe that users run and send back;
`docs/devices.md` is generated from those reports and shows per-device,
per-system pass rates. AndVM ships a probe too, but its device support is
described in prose ("ARM64, Android 10+"), and its public issue tracker carries
the failures (#19 install error, #24 cold-start timeout, #18 memory not freed).

---

## 3. What OneOS does better

- **Auditable.** Every gate is a shell script you can read. When it refuses, it
  says exactly why (`oneos_root.sh:1913`).
- **Honest about its limits.** Its docs list devices that need One UI 8 or newer
  rather than pretending.
- **Licensed.** You can fork, patch and redistribute.
- **Deterministic staging.** Checksums, an installd ABI table, and a fail-closed
  prepare step.

## 4. What AndVM does better

- **Runs on more phones** — Android 10+ ARM64, not Android 16+ Samsung.
- **No root, no Knox trip** — the host system is untouched.
- **Version shims** let one app host guests from 10 to 17, which OneOS cannot.
- **Guest-side root, OTA, ADB, snapshots** — a fuller product surface.
- **Ships its own compatibility probe.**

## 5. What neither can do on the J8

Both require a **64-bit ARM userspace** on the host. The J8 has none. OneOS
additionally requires Android 16/17 and root; AndVM additionally requires an
ARM64 guest image.

| | OneOS | AndVM |
|---|---|---|
| Installs on the J8 | no — `minSdk 31` | no — `INSTALL_FAILED_NO_MATCHING_ABIS` |
| Could run a guest there | no | no |
| Reason it fails | SDK floor + arm64 | arm64 only |

---

## 6. Reusable ideas for a J8-specific implementation

Nothing can be reused as **code** from either project for this device:

- **OneOS** is licensed and readable, but every native helper is aarch64-only
  and every gate assumes SDK 36/37. Its *shell architecture* — preflight →
  prepare → pivot → return, with checksums and a fail-closed stage — is the part
  worth copying, and it is the part `devices/samsung/j8/` in this repository
  already mirrors.
- **AndVM** publishes no source and no license. **Nothing may be copied from
  it.** Its ideas are visible and free to learn from:

| Idea from AndVM | Why it is worth borrowing |
|---|---|
| Per-API shim libraries (`a10`, `a16`) | a 32-bit J8 port would need exactly this shape of shim to host a newer guest |
| EROFS guest images | smaller and read-only by default; OneOS's ext4-only rule is a limitation, not a virtue |
| Shipping a compatibility probe inside the app | this repository's diagnostic APK does the same |
| Nine device capabilities mapped host/virtual/off | a good UX model for a guest that cannot have the real camera or radio |
| Snapshot = state, not just data | the honest way to describe pause/resume |
| "Generic kernel" positioning | it tells the user plainly that the guest shares the host kernel |

## 7. Which one should a J8 owner look at?

**Neither.** Neither installs on a 32-bit-userspace phone, and no amount of
patching changes that from the outside.

If the goal is a modern Android on this hardware, the answer is a flashed
`arm32_binder64` Android 10 image (`ANDROID_GUEST_COMPATIBILITY.md` §2) — which
is also what both projects' authors would tell you, since both explicitly target
64-bit devices.
