# Technology research — ARM32 Android virtual environments

Measured starting point (diagnostic app v0.2.0, run on the device 2026-12-16):

| Fact | Value |
|---|---|
| SoC / platform | msm8953, 8× Cortex-A53 |
| Android | 10 (API 29), One UI 2.0 |
| Userspace | **32-bit only** (`armeabi-v7a`) |
| Kernel | **3.18.124** |
| RAM | 3.46 GB total, **1.01 GB free** |
| Storage | **2.09 GB free** |
| Root | **none** |
| Bootloader | stock |

Those last three numbers decide almost everything below. A guest needs space to
live in, memory to run in, and a kernel that will let it exist. This device is
short on the first two and refuses the third.

Each candidate is scored against ten criteria: ARM32 support, Android 10 host
compatibility, guest Android compatibility, kernel requirements, binder
requirements, root requirements, RAM, storage, graphics, and feasibility here.

---

## 1. QEMU (full-system emulation)

A hypervisor-free emulator: it interprets guest instructions in userspace.

| Criterion | Assessment |
|---|---|
| ARM32 support | Yes — QEMU emulates armv7 well, and there are Android ports of it |
| Android 10 host | Yes, it is just an app; no kernel feature needed |
| Guest Android | An ARM32 Android 10 guest would need an armv7 kernel + system image built for QEMU's virtual devices |
| Kernel requirements | None — the guest brings its own kernel |
| Binder requirements | None — the guest's own kernel provides binder, isolated from the host's |
| Root requirements | None |
| RAM | The emulator plus a guest Android: **1.5–2.5 GB**, against 1.01 GB free |
| Storage | Guest image 1.5–4 GB, against **2.09 GB free** |
| Graphics | Software only (no KVM, no GPU passthrough); Android's SurfaceFlinger would render on the CPU |
| **Feasible on SM-J810G?** | **No.** It would technically start on a device with more RAM and storage, but a Cortex-A53 running interpreted ARM guest code manages roughly 5–15 % of native speed. An Android boot would take tens of minutes, and the memory and storage do not exist here anyway |

QEMU is the only candidate that does not need root or a permissive kernel, which
makes it the honest "it could work on better hardware" answer. It is not an
answer for this phone.

## 2. Linux namespaces (containers)

Mount, PID and user namespaces, plus `pivot_root`. This is what OneOS and AndVM
do: a second Android userspace on the host kernel.

| Criterion | Assessment |
|---|---|
| ARM32 support | Yes, in principle — the guest must also be ARM32 |
| Android 10 host | The *host* side works on Android 10; the guest side does not (see binder) |
| Guest Android | Needs a full ARM32 system+vendor+apex image, which nobody publishes |
| Kernel requirements | `CLONE_NEWNS` (present since 3.8) **and** either root or unprivileged user namespaces |
| Binder requirements | **A private binder context per guest — needs binderfs, Linux 5.0+** |
| Root requirements | Yes: `CAP_SYS_ADMIN` for mount, `pivot_root`, property writes |
| RAM | Guest framework ≈ 700–800 MB + container overhead ≈ 340 MB |
| Storage | 3–10 GB for a full Android image |
| Graphics | Host SurfaceFlinger, or gfxstream in-process (as AndVM does) |
| **Feasible on SM-J810G?** | **No**, on four independent counts: no root, one binder context, 1.01 GB free RAM, 2.09 GB free storage |

The native probe in this app measures the two that software could otherwise
hide: `unshare(CLONE_NEWNS)` and `unshare(CLONE_NEWUSER)`. On a stock Samsung
Android 10 kernel both are expected to return `EPERM`; the app reports whatever
the kernel actually says rather than assuming.

## 3. PRoot

`ptrace`-based fake `chroot`: no namespaces, no root, no kernel features.

| Criterion | Assessment |
|---|---|
| ARM32 support | Yes — PRoot builds for armv7 and is what Termux uses |
| Android 10 host | Yes |
| Guest Android | **No.** PRoot fakes paths, not syscalls. Android's framework needs real binder ioctls on `/dev/binder`, which SELinux denies to app domains, and a `servicemanager` owning handle 0 |
| Kernel requirements | None beyond `ptrace` |
| Binder requirements | Cannot be satisfied |
| Root requirements | None |
| RAM | A Linux userland: 50–300 MB |
| Storage | A minimal Linux rootfs: 100–500 MB — **fits** |
| Graphics | None (no X, no Wayland server on stock Android without extra apps) |
| **Feasible on SM-J810G?** | **Yes — but it runs Linux, not Android.** This is the only genuinely rootless, ARM32-native execution environment that fits this device's resources |

PRoot is the closest valid alternative, and it must be described honestly: it
gives a real ARM32 Linux userland at native speed, not an Android guest.

## 4. LXC

The container engine Anbox and Waydroid build on.

| Criterion | Assessment |
|---|---|
| ARM32 support | Yes upstream |
| Android 10 host | LXC needs cgroups, namespaces and usually root |
| Guest Android | Same image problem as §2 |
| Kernel requirements | cgroup v1/v2, namespaces, `CAP_SYS_ADMIN` |
| Binder requirements | binderfs, Linux 5.0+ |
| Root requirements | Yes |
| **Feasible on SM-J810G?** | **No.** It is the same wall as §2 with more moving parts |

## 5. Android container projects

| Project | Needs | Runs Android 10 guest? | ARM32 host? |
|---|---|---|---|
| **OneOS** | API 36/37 host, arm64, root, 11 GiB free | No (36/37 only) | No |
| **AndVM** | ARM64 host, Android 10+, no root | **Yes** (ships Android 10 shims) | **No** (arm64-v8a only) |
| Anbox | Linux host, binder modules | n/a | No |
| Waydroid | Linux host, binderfs, LXC | n/a | No |
| redroid | Linux host, binderfs, cgroup v2 | Yes | No |
| VirtualApp-style | Nothing | No — runs APKs on the host framework | Yes |

The pattern is unambiguous: every project that actually runs an Android guest
requires a 64-bit ARM userspace, and the three that run one on an Android host
(OneOS, AndVM, and redroid's Android port) all require either root with binderfs
or a kernel built with extra binder devices.

## 6. Android-x86 and other x86 images

Irrelevant here: the J8 is ARM, and Android-x86 targets x86 PCs. Cross-
architecture emulation of x86 on a Cortex-A53 through QEMU is strictly slower
than emulating ARM on ARM.

## 7. ARM32 Android 10 guest images

| Image class | Exists? | Notes |
|---|---|---|
| `arm32_binder64` GSI (flashed) | **Yes** — phhusson's treble_experimentations, Android 10 | For replacing the system partition, not for a container: no `/vendor` |
| `arm` (armv7) GSI, Android 10 | Yes | Same limitation |
| Full ARM32 **container** rootfs (system+vendor+apex) | **No** | Nothing publishes one |
| Android 10 ARM32 image that fits 2.09 GB | Compressed, maybe; installed, **no** | 1.5 GB compressed typically expands to 3–4 GB |

The one thing that exists is the one thing this device cannot use without
flashing, and flashing is out of scope.

## 8. Summary table

| Candidate | Root | Kernel feature | Fits 2.09 GB | Fits 1.01 GB RAM | Android guest? | Verdict |
|---|---|---|---|---|---|---|
| QEMU (TCG) | no | none | no | no | yes (slowly) | not on this phone |
| Namespaces/container | **yes** | **binderfs** | no | no | yes | blocked ×4 |
| PRoot | no | none | **yes** | **yes** | **no** | works, but Linux |
| LXC | **yes** | cgroups + binderfs | no | no | yes | blocked |
| App-level isolation | no | none | yes | yes | no (same framework) | works, not a guest OS |
| Flashed ARM32 GSI | unlock | none | marginal | yes | yes (replaces One UI) | out of scope |

## 9. Conclusion

No genuine Android **guest** architecture fits this device. The two blockers
that no amount of engineering removes are root-with-binderfs (for a container)
and 1.01 GB of free RAM plus 2.09 GB of free storage (for an emulator).

The closest technically valid alternative that runs **today**, rootless, at
native speed, inside this device's resources, is a **PRoot ARM32 Linux userland**.
It is not an Android guest and this document does not pretend it is.
