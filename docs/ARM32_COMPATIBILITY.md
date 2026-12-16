# ARM32 compatibility

## 1. What the J8 actually is

Measured, 2026-12-16:

```
ro.product.cpu.abi        armeabi-v7a
ro.product.cpu.abilist    armeabi-v7a,armeabi
ro.product.cpu.abilist64  (empty)
/system/lib64             absent
/system/bin/app_process64 absent
kernel                    3.18.124
```

A **64-bit kernel with a 32-bit Android userspace**. Treble calls this
`arm_binder64`: the binder driver is 64-bit, every process and library is 32-bit.

Two consequences that are easy to get backwards:

1. **The kernel can execute ARM64 binaries.** `arm_binder64` means the kernel is
   aarch64 with 32-bit compatibility. The native probe in this app confirms the
   userspace side rather than guessing from `uname`.
2. **The userspace cannot supply what an ARM64 guest needs.** An ARM64 guest
   brings its own `/system/lib64`, but it must then be *started* by something,
   and every container runtime in this space starts guests through the host's
   64-bit tooling (`app_process64`, `dex2oat64`, host `lib64` bind mounts). None
   of that exists here.

## 2. Why 32-bit is not a small handicap for a guest runtime

| Requirement | What a 64-bit host provides | What this device provides |
|---|---|---|
| Guest zygote launch | `app_process64` | absent |
| Guest ART images | `dalvik-cache/arm64`, `dex2oat64` | absent |
| Vendor library binding | `/system/lib64/*.so` copied into the guest | absent |
| Guest image ABI | `arm64-v8a` GSIs, published everywhere | none published for containers |
| Host tooling | 64-bit `busybox`, `resetprop`, native helpers | 32-bit only |

Every one of those is a *host-side* requirement, which is why "the guest is
32-bit too, so it should be fine" does not hold. The guest being 32-bit makes
the image problem worse, not better: nobody publishes a 32-bit container image.

## 3. What a genuine ARM32 guest would need

1. **An ARM32 Android 10 image with `/vendor` and `/apex`.** The only ARM32
   Android 10 images in existence are GSIs, which carry `/system` only.
2. **A 32-bit zygote launcher.** `zygote_exec`-style helpers exist only for
   aarch64; a 32-bit one would exec `app_process32`, which this device *does*
   have — so this part is genuinely solvable.
3. **A private binder context.** Unchanged by bitness: still needs binderfs
   (Linux 5.0+) or a custom kernel.
4. **Root**, for mount namespaces, `pivot_root` and SELinux changes.
5. **3–4 GB of storage and ~1 GB of RAM** beyond what One UI is using.

Items 1, 3, 4 and 5 are each individually fatal here.

## 4. What the native probe measures

The app ships `libj8probe.so` for **both** `armeabi-v7a` and `arm64-v8a`. On the
J8 the 32-bit library loads and reports real syscall results:

| Probe | What it answers | Why it matters |
|---|---|---|
| `unshare(CLONE_NEWNS)` | can this process get a mount namespace? | the first step of any container |
| `unshare(CLONE_NEWUSER)` | can a *rootless* process get one? | the only rootless route to a container |
| `pivot_root` prerequisites | is the sequence even reachable? | the pivot itself is not attempted |
| `open /dev/binder` + `BINDER_VERSION` | is the binder device usable from an app? | a guest framework needs binder |
| `open /dev/loop-control` | can a filesystem image be attached? | image-backed guests need it |
| `open /dev/kvm` | is hardware virtualisation exposed? | decides QEMU acceleration |
| `exec /system/bin/true` | can this userspace exec at all? | a sanity check on the whole premise |

Each returns `OK`, `E<errno>` or `NA`. The app never upgrades an `E` to a pass,
and never reports `NA` as success.

## 5. The 32-bit question in one paragraph

A 32-bit Android userspace is not a fault and not a limitation Samsung
apologised for — it is how the J8 shipped, and every app it runs is `armeabi-v7a`.
It only becomes decisive when you try to run a *second Android* on it, because
every runtime that does that was built for 64-bit hosts and ships 64-bit guests.
The honest summary: **the device can run 32-bit Android apps perfectly well, and
cannot host a second Android framework at all.**
