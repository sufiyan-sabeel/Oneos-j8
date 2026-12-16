# J8 runtime architecture

Three candidate architectures, each described as it would actually have to be
built on this device, and each judged on the mechanism rather than on
enthusiasm.

Shared facts: kernel **3.18.124**, 32-bit userspace, SELinux enforcing,
4 GB RAM, Android 10, no root yet.

---

## 1. Architecture A — container beside One UI (the OneOS shape, rebuilt)

```
        ┌─────────────────────────────────────────────┐
        │  host kernel 3.18.124 (arm64)               │
        ├──────────────────┬──────────────────────────┤
        │  One UI 2.0      │  guest Android 10        │
        │  32-bit          │  32-bit                  │
        │  system_server   │  system_server           │
        │  zygote          │  zygote                  │
        │  servicemanager ─┼──► /dev/binder ◄── guest servicemanager
        └──────────────────┴──────────────────────────┘
                     one binder context, one handle 0
```

### How it must work

1. Stage a full arm32 API 29 rootfs under `/data/local/tmp/…`.
2. Enter a mount namespace, bind the guest tree over, `pivot_root` into it.
3. Start the guest's `servicemanager`, then zygote, then `system_server`.
4. Share the host's vendor HALs, or bring the image's own.

### Where it breaks

Step 3 cannot succeed. The guest's `servicemanager` must register as the
well-known handle 0 of a binder context, and the host's `servicemanager`
already owns handle 0 of the only context that exists:

> "there can only be a single service manager ... once a service manager has
> grabbed hold of binder devices they cannot be (easily) reused by a second
> service manager." [cite:467ef19c]

binderfs, which solves this by giving each container its own device set, is
**Linux 5.0+** [cite:467ef19c],[cite:f2ec677a]. Kernel 3.18 predates it by six
years.

### The three possible workarounds, and why each fails here

| Workaround | What it costs | Verdict |
|---|---|---|
| Recompile the kernel with `CONFIG_ANDROID_BINDER_DEVICES="binder,hwbinder,vndbinder,binder2,hwbinder2,vndbinder2"` | a custom kernel, flashed; Knox trips; the brief forbids kernel modification | **rejected by constraint** |
| Backport binderfs to 3.18 | a kernel patch series, also flashed | same |
| Virtualise binder in userspace with `ptrace` | intercept every `ioctl` on the binder fd for every guest process, and re-map object pointers; the guest's `system_server` does tens of thousands of transactions a second | **not viable** — this is a research project, not a runtime |

### Verdict

**Blocked.** Not by OneOS, by the kernel. This is the same wall Anbox, Waydroid
and redroid all hit, which is why every one of them requires binderfs.

---

## 2. Architecture B — full virtual machine

```
   ┌──────────────────────────────────────────────┐
   │ QEMU (TCG, no KVM) inside the host userspace │
   │   ┌──────────────────────────────────────┐   │
   │   │ guest kernel + guest Android 10      │   │
   │   │ its own binder context (virtualised) │   │
   │   └──────────────────────────────────────┘   │
   └──────────────────────────────────────────────┘
```

### Why it is the only *architecturally* clean option

The guest brings its own kernel, so it has its own binder driver instance and
its own handle 0. Every problem in §1 disappears. This is what a hypervisor is
for.

### Why it is not the right answer here

| Factor | Reality |
|---|---|
| KVM | `/dev/kvm` is not present on a stock Samsung Android 10 kernel; KVM also needs `CONFIG_KVM` and EL2 |
| So the only option is TCG | full instruction interpretation |
| Speed | roughly 5–15 % of native on a Cortex-A53 at 1.8 GHz |
| Boot time | tens of minutes for a first boot, and dex2oat inside the guest would be brutal |
| RAM | guest needs its own 1.5–2 GB, plus the host's 1.8 GB |
| Display | needs a virtual GPU path back into the host's SurfaceFlinger |
| Verdict | **technically possible, practically unusable** |

### Verdict

**Feasible but pointless.** It is honest engineering to say so rather than to
build it and report a phone that takes 20 minutes to boot.

---

## 3. Architecture C — app-level isolation (no root, no guest framework)

```
   ┌──────────────────────────────────────────────┐
   │  One UI 2.0 framework (the only one)         │
   │   ├── host user 0                            │
   │   └── second user / work profile             │
   │        └── isolated apps, own /data/user/10  │
   └──────────────────────────────────────────────┘
```

### What it gives you

- A genuinely separate app sandbox with separate storage, separate accounts and
  separate encryption keys.
- No kernel change, no root, no image, no flashing.
- Native speed, because nothing is emulated.

### What it does not give you

- A second Android *framework*. There is one `system_server`, one Settings, one
  launcher stack. It is isolation of apps, not of the system.
- Freedom from One UI: the second user runs One UI.

### On this device

Android 10 has multi-user. Samsung does not expose it in Settings, but ships
**Secure Folder**, which is exactly this mechanism with a Knox front end. If
"a second environment on my phone" is the goal rather than "a second Android
framework", this already exists on the device and needs no work at all.

### Verdict

**Works today.** Not a port, and it should be named honestly as such.

---

## 4. Architecture D — replace the system (flashed ROM)

```
   bootloader unlock → recovery → flash arm32_binder64 API 29 image
   → one Android on the phone, native speed
```

| Factor | Reality |
|---|---|
| Image | exists: `arm32_binder64`, Android 10, A-only, legacy `ab` naming — see `ANDROID_GUEST_COMPATIBILITY.md` §2 |
| Kernel | untouched — the image runs on the stock vendor partition's kernel |
| Speed | native, because there is one framework |
| RAM | comfortable, with ~1.9 GB headroom (`MEMORY_BUDGET.md`) |
| Reversibility | good — a stock firmware re-flash restores One UI |
| Cost | One UI is gone while the ROM is installed; bootloader unlock wipes the phone |
| Verdict | **the only path that actually delivers a second Android on this hardware** |

Note the naming: this is not a *guest*. There is no host left to be a guest of.
That is precisely why it works.

---

## 5. Side-by-side

| | A container | B VM | C app isolation | D flashed |
|---|---|---|---|---|
| Second Android framework | yes | yes | **no** | yes (the only one) |
| Root required | yes | yes | no | unlock, not root |
| Kernel change | **required** | no | no | no |
| Works on J8 kernel 3.18 | **no** | yes | yes | yes |
| Native speed | yes | **no** | yes | yes |
| One UI preserved | yes | yes | yes | **no** |
| Effort | very high, and blocked | high | none | low |
| Honest verdict | blocked | pointless | not a runtime | **recommended** |

---

## 6. The deciding sentence

A guest Android framework on this phone needs a second binder context. The
kernel offers one. Everything else — memory, images, CPU, SELinux — is
solvable or secondary. That single kernel fact is what makes the container
family impossible and the flashed family the answer.
