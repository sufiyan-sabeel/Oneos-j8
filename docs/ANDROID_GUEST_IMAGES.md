# Android guest images — what exists, and what fits

Free storage measured on the device: **2.09 GB**. That number is the spine of
this document.

---

## 1. Three different things called "a guest image"

| Kind | Contains | Used by | Typical size |
|---|---|---|---|
| **GSI** (generic system image) | `/system` (+ `/product`, `/system_ext`) | a **flashed** ROM; reuses the device's `/vendor` and boot image | 350–800 MB compressed, 2–4 GB installed |
| **Full rootfs** | `/system`, `/vendor`, `/product`, `/apex`, `/odm` | a **container** | 3–10 GB installed |
| **Container image** | full rootfs, built to assume no vendor HALs from the host | redroid, Waydroid, AndVM, OneOS | 4–10 GB installed |

A GSI is not a container image. It has no `/vendor`, so a container built from
one cannot bring up HALs. This distinction decides most of what follows.

---

## 2. What actually exists for ARM32 Android 10

| Image | Exists | Source | Usable here? |
|---|---|---|---|
| `arm32_binder64` Android 10 GSI, A-only | **yes** | phhusson `treble_experimentations`, Android 10 ("quack") | Only by flashing — out of scope |
| `arm` (armv7) Android 10 GSI, A-only | **yes** | same | Only by flashing |
| Android 10 ARM32 **container** rootfs | **no** | — | — |
| Android 10 ARM32 image under 2.09 GB installed | **no** | — | — |
| Android 9 ARM32 GSI | yes | same | older, same flashing limitation |

The J8 launched with Android 8.0 and is **non-system-as-root**, so the correct
phh asset for it is the legacy `ab`-named one even though the device is A-only.
That matters only for the flashing path.

---

## 3. The storage arithmetic

| Item | Size |
|---|---|
| Free on `/data` (measured) | **2.09 GB** |
| Smallest ARM32 Android 10 GSI, compressed | ~350 MB |
| …expanded onto a filesystem | 2–4 GB |
| Smallest **container** rootfs anyone publishes (arm64 only) | 3.9 GB |
| OneOS's reference image | 10.2 GB |
| AndVM's seed image inside its APK | 91 MB (seed only; the guest ROM is fetched separately and is larger) |

A compressed GSI might squeeze into 2.09 GB. An *installed, running* Android
system does not: it needs the extracted system tree, the guest's own `/data`,
dalvik caches, and room for the guest to write. Even the most optimistic
arm32 container image would need roughly double what is free.

**Conclusion: no guest image that can boot fits in the measured free space.**

---

## 4. What would have to be true for an image to work here

| Requirement | Needed | Device |
|---|---|---|
| ABI | `armeabi-v7a` | ✓ (userspace is 32-bit) |
| SDK | 29 or lower | ✓ (host is 29) |
| Layout | A-only, legacy `ab` for non-SAR | ✓ |
| Vendor | present in the image (container) or reused from the device (flashed) | ✗ for containers |
| Installed size | ≤ ~1.5 GB to leave room to run | ✗ |
| Binder | a private context | ✗ |
| Root | mount, pivot, labels | ✗ |

Three of seven are satisfied. The four that are not are the four that matter.

---

## 5. Validating an image before staging (for anyone who tries anyway)

The rules this repository applies, and that any future runtime should apply
before it writes a byte:

| Check | Accept | Reject |
|---|---|---|
| Container format | ext4 (magic `0xEF53` at byte 1080), sparse (`0xED26FF3A` at 0), EROFS (`0xE0F5E1E2` at 1024) | anything else |
| ABI in the image's `build.prop` | `armeabi-v7a` present | arm64-only |
| SDK | ≤ 29 | > 29 |
| SAR layout | matches the host | mismatch → unbootable |
| VINTF | `/system/etc/vintf/manifest.xml` present | absent |
| Installed size | fits free space with ≥ 500 MB left | larger |
| `/vendor` | present (container) | absent |

`tools/apk_vs_j8.py` applies the same idea to APKs: it reads the ABI set and
refuses what the device cannot install.

---

## 6. Summary

- A matching **flashed** image exists. Flashing is out of scope for this work.
- A matching **container** image does not exist, and would not fit if it did.
- The measured 2.09 GB is the binding constraint after root and binder, and it is
  the one the user can most easily change — freeing storage is the only lever
  here that moves without unlocking the bootloader.
