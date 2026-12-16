# Android guest image compatibility

What image could a guest runtime on the J8 actually boot? This separates the
three things people mean by "guest image", because they are not interchangeable.

| Kind | What it contains | Used by |
|---|---|---|
| **GSI** (generic system image) | `/system` only (plus `/product`, `/system_ext` in later builds) | a **flashed** ROM — it replaces the host's system partition and reuses the host's `/vendor` and boot image |
| **Full rootfs image** | `/system`, `/vendor`, `/product`, `/apex`, `/odm` | a **container** — nothing comes from the host |
| **Container image** (redroid/Waydroid style) | full rootfs, built to be container-friendly (no vendor HAL assumptions) | a **container** |

A GSI is **not** a container rootfs. It has no `/vendor`, so a container built
from a GSI alone cannot bring up HALs. This distinction decides most of what
follows.

---

## 1. Architecture classes

AOSP's own GSI build targets, from the Android source documentation
[cite:93aee7f9]:

| GSI | CPU arch | Binder bitness | System-as-root |
|---|---|---|---|
| `gsi_arm` | ARM (32-bit) | 32 | yes |
| `gsi_arm64` | ARM64 | 64 | yes |
| `gsi_x86` | x86 | 32 | yes |
| `gsi_x86_64` | x86-64 | 64 | yes |

The J8 is **not** `gsi_arm`. It is the third class: 32-bit userspace with a
64-bit binder interface. AOSP notes that from Android 9 the 32-bit binder
interface was dropped, so 32-bit GSIs also use the 64-bit binder
[cite:93aee7f9]. That is what "`arm_binder64`" means, and it is why the plain
`arm` class is *not* the right target even though the userspace is 32-bit.

The community naming for that class is `arm32_binder64` [cite:3d056513].

---

## 2. Does an Android 10 image for this class exist?

**Yes.** This corrects a claim in the earlier report in this package, which said
32-bit Android 10 GSIs stopped at Android 9. That was wrong.

phhusson's `treble_experimentations` builds Android 10 ("quack") for all three
ARM classes, A-only and A/B
[cite:3d056513],[cite:e185ab53]. The release asset list for v217 includes:

```
system-quack-arm-aonly-vanilla.img.xz               363.0 MB
system-quack-arm32_binder64-aonly-vanilla.img.xz    352.5 MB
system-quack-arm32_binder64-aonly-gapps.img.xz      505.3 MB
system-quack-arm64-aonly-vanilla.img.xz             491.6 MB
```

`arm32_binder64-aonly` is the J8's exact architecture class. It exists, it is
public, and it is ext4 after decompression.

### The non-system-as-root wrinkle

The J8 **launched with Android 8.0** and was updated to Android 10. AOSP's GSI
notes cover exactly this case:

> "The legacy GSI build target named `aosp_$arch_a` had been phased out. For the
> devices upgraded from Android 8 or 8.1 to Android 10 with ramdisk and
> non-system-as-root, use the legacy GSI `aosp_$arch_ab`." [cite:93aee7f9]

So the correct phh asset for a J8 is the **`ab`**-named one even though the
device is A-only — `system-quack-arm32_binder64-ab-vanilla.img.xz`. Verify the
SAR layout on your own unit (`ro.build.system_root_image`, or check whether the
ramdisk holds `init`) before trusting this.

---

## 3. Compatibility, by path

### 3.1 Flashed (replaces One UI)

| Requirement | J8 | Status |
|---|---|---|
| Image class | `arm32_binder64`, A-only, legacy `ab` naming | **available** |
| Android version | API 29, matches the device's vendor level | **available** |
| Vendor compatibility | J8 shipped with Treble and a VNDK 29 vendor image | likely — the GSI's whole purpose is this |
| Bootloader | must be unlocked | **not yet** |
| Recovery | a community recovery for `j8y18lte` | reported to exist; verify for your exact model |
| Risk | unlock wipes the phone; keep a stock firmware copy | — |

This is the only path where a second Android genuinely runs at native speed on
this hardware, because there is only ever one framework in RAM.

### 3.2 Container (runs beside One UI)

| Requirement | J8 | Status |
|---|---|---|
| Full rootfs image (system+vendor+apex), arm32, API ≤29 | none published for containers | **missing** |
| Private binder context | **kernel 3.18 has one, no binderfs** | **blocked** |
| Vendor HALs inside the guest | would have to come from the image, not the host | **missing** |
| RAM for two frameworks | see `MEMORY_BUDGET.md` | tight but secondary |

Even with a perfect arm32 image, §3.2's second row stops it. The image question
is moot until binder is solved.

### 3.3 VM

Any arm32 or arm64 image works in principle, because the guest brings its own
kernel. Speed is the problem, not compatibility — see
`INDEPENDENT_RUNTIME_RESEARCH.md` §1.2.

---

## 4. Image properties a runtime must check before staging

These are the checks that catch a wrong image before it costs a boot:

| Property | Where | Accept | Reject |
|---|---|---|---|
| Container format | superblock magic at byte 1080 (`0xEF53` = ext4), 0 (`0xED26FF3A` = sparse), 1024 (`0xE0F5E1E2` = erofs) | ext4 | erofs |
| ABI | `ro.product.cpu.abilist` in the image's `build.prop` | `armeabi-v7a` present | arm64-only image |
| SDK | `ro.build.version.sdk` | 29 or lower | higher than the host's vendor level |
| SAR layout | presence of `/system/system` | matches the host | mismatch → unbootable |
| VINTF | `/system/etc/vintf/manifest.xml` | present | absent |
| Size | raw image bytes | fits `/data` with headroom | larger than free space |

The J8 profile's probe already collects the host side of each of these; the
image side is read from the image file.

---

## 5. Summary

- A matching **flashed** image exists and is the realistic path.
- A matching **container** image does not exist, and would not boot even if it
  did, because of binder.
- A **VM** image exists and would run too slowly to be useful.
- The earlier "32-bit GSIs stopped at Android 9" claim in this package was
  wrong and is corrected here and in `PORTING_ROADMAP.md`.
