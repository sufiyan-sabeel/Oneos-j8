# AndVM on the Galaxy J8 (SM-J810G): compatibility

Short answer: **AndVM cannot be installed on this phone.** The failure happens at
installation, before any question about guests, memory or root arises. This is
the one project of the three audited where the blocker is the package itself
rather than the runtime.

---

## 1. The device

| Property | Value | Status |
|---|---|---|
| Model | SM-J810G, codename `j8y18lte` | verified |
| Android | 10 (API 29), One UI 2.0 | verified |
| Userspace | **32-bit only**; `ro.product.cpu.abilist` = `armeabi-v7a,armeabi` | verified |
| ABI list 64 | empty | verified (32-bit-only userspace) |
| Kernel | 3.18.124 | verified |
| RAM / storage | 4 GB / 64 GB | verified |
| Root | none (stock, unrooted) | per the brief |

## 2. The app

| Property | Value |
|---|---|
| Package | `com.lerist.andvm` |
| Version | 0.0.11 BETA (14) |
| `minSdkVersion` | 29 → installs on Android 10 ✓ |
| `targetSdkVersion` | 37 |
| **`native-code`** | **`arm64-v8a` only** — 102 `.so` files, no `armeabi-v7a` |
| Size | 181 MB |

---

## 3. The blocking check

Android will not install an APK that carries native libraries for no ABI the
device supports. The J8 advertises `armeabi-v7a,armeabi`; the APK carries only
`arm64-v8a`. The installer refuses with:

```
INSTALL_FAILED_NO_MATCHING_ABIS
```

The APK is not a thin wrapper that could fall back to a pure-Java path: 102
native libraries hold the entire runtime — the container engine, the guest init,
the EROFS toolchain, the graphics stack, the HAL bridges. Without them there is
nothing to run.

### This is not an inference about intent

The project says the same thing in three independent places:

1. **Official site:** "The current app requires an Android 10 or later **ARM64**
   phone."
2. **The APK:** `native-code: 'arm64-v8a'`, nothing else.
3. **Its own issue tracker:** issue #27, "Inquiry About 32-bit ARM Support for
   AndVM", asks exactly this question — a user reports their device is 32-bit
   and the APK requires 64-bit. The issue is **open with no maintainer reply**,
   so there is no announced plan for 32-bit support.

A community write-up also states plainly that 32-bit devices are unsupported
(issue #27 is cited there as the source).

---

## 4. Even if it installed

Hypothetically, suppose a 32-bit build existed. Four more gates would follow,
and the first two are the same walls documented for OneOS:

| # | Gate | AndVM's requirement | J8 | Verdict |
|---|---|---|---|---|
| 1 | **Guest ABI** | Guests are ARM64 GSIs. The ROM repository's every screenshot is `AOSP-ARM64`, `AluminiumOS-GSI`, `AndVM-Lite` at Android 12/17, `ColorOS 17`, `Flyme 12` | 32-bit userspace cannot execute an ARM64 guest framework | **block** |
| 2 | **Guest Android version** | Android 10–17 guests. Android 10 *is* supported (the APK ships `assets/guest/android-10/native/*` encoders and API-29 HIDL shims), so this one is **fine** | API 29 | pass |
| 3 | **Binder context** | The engine `pivot_root`s into the guest and starts a guest `init` → `zygote` → `system_server`, sharing `/dev/binder` and `/dev/hwbinder` | kernel 3.18 has one binder context and no binderfs; a second `servicemanager` cannot register | **block**, unless the guest reuses the host's — which is what OneOS does, and it still needs the host's daemon ABI to match |
| 4 | **Memory** | Android 12–17 guests; issue #18 reports memory is not returned after a VM is closed | 4 GB | high risk |

So the Android version gate — the one that kills OneOS outright — **passes**
here. AndVM genuinely supports Android 10 guests. That makes it a closer fit
than OneOS in one dimension and no better in the two that decide the outcome.

---

## 5. Comparison of the three projects against this device

| Gate | OneOS | Independent runtime (container) | **AndVM** |
|---|---|---|---|
| Installs on API 29 | no (`minSdk 31`) | n/a | **yes (`minSdk 29`)** |
| Native ABI | arm64 only | arm64 only | **arm64 only** |
| Guest Android 10 support | no (36/37 only) | would need building | **yes** |
| Guest ABI | arm64 | arm64 | **arm64** |
| Binder context on kernel 3.18 | one only | one only | one only |
| Net verdict | blocked | blocked | **blocked, at install** |

AndVM is the closest of the three to the device in *intent* — it is the only one
that would run an Android 10 guest — and the furthest in *practice*, because the
package cannot be installed at all.

---

## 6. What would have to change

For AndVM on this phone, in the order it must happen:

1. **The project ships a 32-bit build** (`armeabi-v7a`), which is not announced
   and which its architecture makes expensive: every one of the 102 native
   libraries, the guest init, the EROFS toolchain and the gfxstream/ANGLE stack
   would need a 32-bit port.
2. **A 32-bit guest image exists.** Every guest the project names is ARM64. A
   32-bit Android 10 GSI exists in the community (`arm32_binder64`, see
   `ANDROID_GUEST_COMPATIBILITY.md` §2), but AndVM does not ship one and its
   adapter targets ARM64 GSIs.
3. **A binder context is available**, i.e. binderfs (Linux 5.0+) or a kernel
   with extra binder devices. Kernel 3.18 has neither.

Step 1 is not in your control and is not on the project's roadmap. That ends it.

---

## 7. What to do instead

- **On this phone, to run AndVM:** nothing. It is not installable.
- **To see AndVM work:** on any ARM64 Android 10+ phone. The APK is public and
  signed; it needs no root and no bootloader unlock, and it does not touch the
  host system.
- **To get a second Android on the J8:** the flashed `arm32_binder64` Android 10
  image in `ANDROID_GUEST_COMPATIBILITY.md` §2, accepting the loss of One UI and
  Knox.
- **To diagnose the J8:** the diagnostic APK built in this repository, which
  reports all of the gates above on the device itself.

---

## 8. What was not tested

Nothing was installed on the phone; no device was attached to this environment.
The install-failure verdict is derived from the APK's declared ABI set and the
device's declared ABI list — both read from published artifacts — and it is
corroborated by the project's own requirement statement and its open issue #27.
It is a package-manager rule, not a benchmark. It has not been reproduced on
hardware, because no hardware was available.
