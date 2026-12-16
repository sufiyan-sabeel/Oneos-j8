# Rootless vs rooted on the J8

Two development paths, evaluated against the measured device: Android 10, ARM32,
kernel 3.18.124, no root, 1.01 GB free RAM, 2.09 GB free storage.

---

## 1. What root actually provides

Not "more permissions" in the abstract — four specific capabilities that a guest
runtime cannot work without:

| Capability | Why a guest needs it | Without root |
|---|---|---|
| `mount` / `umount` | bind the guest tree, tmpfs over `/data_mirror`, loop-mount an image | `EPERM` |
| `pivot_root` | make the guest root the root of the session | `EPERM` |
| `chown` / `chcon` on the staged tree | the guest's `/data` must look like a real `/data` to its own SELinux policy | `EPERM` |
| `setprop` on `ro.*` / `persist.*` | present the guest's properties to its framework | denied |

Every container runtime in this space does all four. OneOS does them and says so;
AndVM achieves a comparable result another way (see §4).

## 2. Path A — rootless

### What is genuinely achievable rootless

| Capability | Achievable? | Evidence |
|---|---|---|
| Read every device fact | **yes** | this app does it, with no permissions |
| Run a **Linux** userland (PRoot) | **yes** | PRoot is `ptrace`-based; no kernel feature, no root |
| Isolate Android **apps** (work profile, Secure Folder, VirtualApp-style) | **yes** | uses the existing framework, separate user or separate process |
| Obtain a mount namespace via unprivileged user namespaces | **measured, not assumed** | the app's native probe calls `unshare(CLONE_NEWUSER)` and reports the errno |
| Start a second Android framework | **no** | needs binder, labels, mounts and `pivot_root` |
| Attach a filesystem image (loop device) | **no** | `/dev/loop-control` is not accessible to apps |

The app measures the user-namespace question rather than asserting it, because
it is the one rootless door that could theoretically open. On a stock Samsung
Android 10 kernel the expected answer is `EPERM`; whatever the device returns is
what the app reports.

### What rootless would look like if it worked

Even with unprivileged user namespaces, the guest still needs a **binder
context**. binderfs is Linux 5.0+, and this kernel is 3.18. So the rootless path
is not "harder", it is closed at the second step.

## 3. Path B — rooted

### What root would add, concretely

| Gain | Value on this device |
|---|---|
| Real mount namespaces and `pivot_root` | necessary, but not sufficient |
| Loop-mount an image | yes — and then the 2.09 GB limit applies |
| `setenforce 0` for the session | yes |
| Property virtualisation | yes |
| A second binder context | **no** — that is a kernel feature, not a permission |
| Enough RAM and storage | **no** |

### The costs, on this specific phone

1. **Bootloader unlock wipes the device** and trips Knox (`0x1`) permanently —
   Secure Folder, Samsung Pay and some banking apps stop working, even after
   re-locking.
2. **No KernelSU.** Official KernelSU targets GKI 5.10+; a 3.18 Samsung kernel
   needs a hand-ported patch, i.e. a custom kernel and a flash.
3. **Magisk is the plausible route** (it still supports API 29), but it needs the
   unlock first.
4. **Flashing is out of scope** for this mission and for the device's safety
   rules.

## 4. How AndVM avoids the root question

AndVM reports running without root and without unlocking. Its 181 MB APK
contains `unshare`, `setns` and `pivot_root` strings in `libandvm_sc.so`, so it
is doing namespace work; how it obtains the privilege is not visible in the
obfuscated binary. Two explanations fit: unprivileged user namespaces on kernels
that allow them, or a userspace filesystem/loader arrangement that avoids a real
mount. Either way it is **arm64-only**, so none of it transfers to this device.

## 5. Verdict

| Path | Genuine Android guest | Rootless Linux | Effort | Risk |
|---|---|---|---|---|
| A. Rootless | **no** | **yes** | low | none |
| B. Rooted | still **no** (binder, RAM, storage) | yes | high | unlock + Knox + flash |

**Rooting this phone would not produce a guest.** It would produce mount
permissions for a guest that still cannot register its own service manager, still
has nowhere to store its image, and still has 1.01 GB of free RAM.

The honest recommendation is therefore unusual but simple: **do not root for
this**. If a second environment is the goal, the rootless options in Path A are
the only ones that fit, and they are not an Android guest.

## 6. Safety

Nothing in this repository roots, unlocks or flashes anything. The app requests
no permission and no root, runs no privileged command, and its native probe
attempts only operations that affect a forked child which exits immediately. The
stock firmware is untouched.
