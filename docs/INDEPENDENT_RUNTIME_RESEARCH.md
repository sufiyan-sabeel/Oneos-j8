# Independent Android guest runtime — technology research

Question: can an **independent** Android guest environment (not OneOS, not a
launcher, not a theme) run on the Galaxy J8 SM-J810G?

This document surveys the approaches that exist, states what each needs from the
device, and scores each against what the J8 actually provides. It does not
assume OneOS's design is the only one.

**Constraints fixed by the device (from `J8_DEVICE_COMPATIBILITY.md`):**

| Constraint | Value | Consequence |
|---|---|---|
| Kernel | 3.18.124 | predates binderfs (Linux 5.0), BPF ring buffers (5.8), cgroup v2 in full |
| Userspace | 32-bit only (`arm_binder64`) | a 64-bit guest process is possible only if it brings its own `/system/lib64` |
| SELinux | enforcing | an unrooted app cannot open `/dev/binder` directly |
| RAM | 4 GB | one framework is comfortable, two is tight |
| Android | 10 (API 29) | the guest must be API 29 or older to share anything |
| Root | none | every container approach needs it |

---

## 1. The approaches that exist

### 1.1 Container / chroot-style (what OneOS, Anbox, Waydroid, redroid are)

Boot a second Android userspace on the **host kernel**, in a mount namespace,
with `pivot_root`. No hypervisor. The guest runs natively at full speed.

| Project | Host | Kernel features required |
|---|---|---|
| OneOS / OneLineage | Android (rooted Samsung) | mount ns, pivot_root, **shared binder** |
| Anbox | Linux | binder + ashmem modules, mount ns |
| Waydroid | Linux | binder (binderfs), LXC, Wayland |
| redroid | Linux (server) | **binderfs**, memfd, cgroup v2 |

The universal requirement is **a private binder device per container**. This is
the crux of the J8 analysis and is treated in full in
`J8_RUNTIME_ARCHITECTURE.md` §3.

### 1.2 Full virtual machine

A hypervisor runs a complete guest kernel and guest Android.

| Project | Needs | On the J8 |
|---|---|---|
| QEMU with KVM | `/dev/kvm`, guest kernel, ARM virtualization extensions exposed | no `/dev/kvm` on stock Samsung Android 10; KVM also needs the kernel built with `CONFIG_KVM` and EL2 available |
| QEMU with TCG (pure emulation) | nothing but CPU and RAM | works in principle, but interprets every instruction |
| Android Virtualization Framework (AVF / pKVM) | Android 13+ with pKVM, `vm` system service | did not exist in Android 10 |
| crosvm | AVF | same |

TCG is the only VM option. On a Cortex-A53 at 1.8 GHz, TCG runs guest code at
roughly 5–15 % of native speed; an Android boot that takes 30 s natively would
take tens of minutes, and the guest would need its own 1.5–2 GB of the phone's
4 GB. This is a technical possibility and a practical dead end.

### 1.3 App-level virtualisation (no root)

Runs APKs inside a host app's own process, faking `PackageManager` and
`ActivityManager` so the guest app cannot tell it is not installed.

| Project | What it really is | Android framework? |
|---|---|---|
| VirtualApp / VirtualXposed | a process + PM/AM shim inside one app | **no** — the guest app runs on the *host's* framework |
| DroidPlugin, VirtualAPK | same idea, older | no |
| Island / Shelter | Android **work profile** via DevicePolicyManager | no — same framework, separate user |
| Samsung Secure Folder | Knox workspace, a second user with its own data | no — same framework, separate user |

These are real and they work on the J8 unrooted. None of them is "a separate
Android framework"; they are isolation of *apps*, not of the system. Worth
knowing, not worth calling a port.

### 1.4 Userspace emulation / PRoot

`proot` (used by Termux `proot-distro`) fakes `chroot` with `ptrace`. It runs a
Linux distribution on Android with no root and no kernel features.

It cannot run an Android framework: Android needs real binder ioctls, real
`/dev/binder` access (SELinux-denied to app domains), and a `servicemanager`
owning the binder context. `ptrace` interception does not create a binder
context.

### 1.5 Multi-user (Android's own second environment)

Android 10 supports multiple users; each gets its own `/data/user/N`, its own
package state and its own running apps. This is a genuine second *environment*
sharing one framework.

On Samsung, `Settings > Users` is not exposed. Enabling it needs root
(`setprop fw.max_users`, `pm create-user`), or an OEM-provided front end —
which is exactly what Secure Folder is.

---

## 2. Scored against the J8

| Approach | Root | Extra kernel features | Guest image | Speed | Verdict on J8 |
|---|---|---|---|---|---|
| Container, shared binder (OneOS-style) | yes | **binderfs or extra binder devices** | full rootfs, API ≤29, arm32 | native | **BLOCKED** — kernel 3.18 has one binder context (§3) |
| Container, private binder | yes | **binderfs** | same | native | **BLOCKED** — binderfs is Linux 5.0+ |
| Container, kernel recompiled with extra binder devices | yes | kernel patch + flash | same | native | possible in theory; violates "no kernel modification, no flashing" and trips Knox |
| Full VM (TCG) | yes | none | any API, arm32 | 5–15 % native | **possible, unusable** |
| Full VM (KVM) | yes | `/dev/kvm`, `CONFIG_KVM` | any | native | **absent** on stock kernel |
| App virtualisation | **no** | none | none | native | **works** — but it is app isolation, not a runtime |
| Work profile / Secure Folder | **no** | none | none | native | **works** — a second user, not a second framework |
| PRoot Linux | **no** | none | Linux distro | ~native | **works** — not Android |
| Flashed GSI/ROM | yes (unlock) | none | API 29 arm32 **exists** | native | **works** — replaces One UI, is not a guest |

---

## 3. The one finding that decides everything

Every container approach needs the guest to own a binder context, because
Android's `servicemanager` must be the well-known handle 0 of that context.
Christian Brauner, who wrote binderfs, states the problem plainly:

> "Android has a service manager which is used to translate addresses to bus
> names and only the address of the service manager itself is well-known. The
> service manager is registered through an ioctl and **there can only be a
> single service manager**. This means once a service manager has grabbed hold
> of binder devices they cannot be (easily) reused by a second service
> manager." [cite:467ef19c]

binderfs exists to fix exactly this, and it is a **Linux 5.0** feature
[cite:467ef19c],[cite:f2ec677a]. The J8 runs kernel **3.18.124**.

The pre-binderfs workaround is to compile the kernel with extra devices via
`CONFIG_ANDROID_BINDER_DEVICES` — which means recompiling and flashing a kernel
[cite:f098d21f]. The brief forbids exactly that, and on a Knox device it is the
most damaging thing you could do.

---

## 4. What this research concludes

1. **No independent Android framework can run as a guest on the J8** without a
   kernel that provides more than one binder context. That is not an OneOS
   limitation; it is the same wall Anbox, Waydroid and redroid all hit, which is
   why all three require binderfs.
2. **A full VM is technically possible** with QEMU/TCG and is not worth building
   on a Cortex-A53 with 4 GB of RAM.
3. **Two things do work without touching the kernel**: Android's own multi-user
   isolation (as Secure Folder ships it) for app-level separation, and a
   flashed community ROM for an actual second Android.
4. The honest recommendation is in `FINAL_FEASIBILITY.md`.
