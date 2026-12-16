# Resource budget — measured

Unlike `MEMORY_BUDGET.md` (which models a hypothetical two-framework setup), this
document starts from numbers the diagnostic app read on the device on 2026-12-16.

## 1. What the device reported

| Resource | Value | Source |
|---|---|---|
| Total RAM | **3.46 GB** | `ActivityManager.MemoryInfo.totalMem` |
| Available RAM | **1.01 GB** | `MemoryInfo.availMem` at diagnostic time |
| Free storage | **2.09 GB** | `StatFs("/data").getAvailableBytes()` |
| Low-RAM device flag | reported by the framework | `ActivityManager.isLowRamDevice()` |

3.46 GB of total RAM on a 4 GB phone is normal: the kernel, modem firmware and
GPU carve-out take the rest before userspace sees it.

## 2. What a guest would need

| Item | Estimate | Basis |
|---|---|---|
| Guest `system_server` | 260 MB | AOSP 10, light configuration |
| Guest zygote | 70 MB | 32-bit |
| Guest surface compositor | 60 MB | second instance |
| Guest servicemanager / netd / installd / keystore | 110 MB | five daemons |
| Guest SystemUI + launcher | 150 MB | one screen, no widgets |
| HAL bridges | 90 MB | audio, camera, sensors, radio shims |
| ART structures for a second framework | 120 MB | separate dalvik cache |
| Double page cache for two `/system` trees | 180 MB | unavoidable |
| **Subtotal, guest side** | **1040 MB** | |
| Host still resident (frozen One UI: zygote stopped, apps killed) | ~900 MB | measured total minus guest |
| **Total demand** | **~1940 MB** | |

Against **3.46 GB total**. On paper that fits with about 1.5 GB to spare.

## 3. Why it still does not happen

Three reasons, in order of decisiveness:

1. **Free RAM at diagnostic time was 1.01 GB.** The host was not frozen and One
   UI was live. A container runtime must stop the host zygote and kill background
   apps before the guest starts — that is what OneOS does, and it is why the
   paper number is reachable at all. It is also why memory is *not* the blocker.
2. **Storage: 2.09 GB free.** No guest image fits. This is the hard one.
3. **Binder.** Independent of both.

So the memory budget is the one resource that would be workable. Reporting
otherwise would be wrong.

## 4. Storage budget

| Item | Size |
|---|---|
| Free now | 2.09 GB |
| Smallest plausible ARM32 Android image, installed | 2–4 GB |
| Guest `/data` (first boot, caches) | 500 MB+ |
| **Headroom after a minimal image** | **negative** |

Storage is the binding constraint that the user can actually move: deleting
media, moving photos to an SD card or a PC, and clearing app caches all raise
this number. Even doubled, it would not reach the 3.9 GB that the smallest
published container rootfs needs.

## 5. Startup and thermal

| Concern | Assessment |
|---|---|
| Cold start | A guest framework's first boot includes dex2oat for its own system apps; on a Cortex-A53 with 4 GB of RAM and a live host, expect minutes, not seconds |
| Sustained load | 8× A53 at 1.8 GHz with no big cores; a guest plus host will thermally throttle within minutes |
| Low-memory behaviour | `lmkd` will kill the *host's* background apps first, which can include the launcher — the visible symptom is One UI restarting under the guest |

**No performance claim is made here.** There is no benchmark, because there is no
working guest to benchmark. What is stated is the budget arithmetic, which is
enough to show that storage and binder decide the outcome before performance
would matter.

## 6. What the app does with these numbers

The guest manager's precondition pipeline uses exactly these thresholds:

| Step | Threshold | Measured on the J8 |
|---|---|---|
| Storage for the image | ≥ 1.5 GB free | 2.09 GB → **passes the threshold, fails the real requirement** |
| Available memory | ≥ 1.2 GB free | 1.01 GB → **fails** |
| Mount namespace (native) | `unshare(CLONE_NEWNS)` returns OK | expected `EPERM` → **fails** |
| User namespace (native) | `unshare(CLONE_NEWUSER)` returns OK | expected `EPERM` → **fails** |
| Binder context | binderfs or >3 nodes | 3 nodes → **fails** |
| Root | a root manager present | none → **fails** |

Note the first row deliberately: 1.5 GB is the *floor for the smallest image*,
and 2.09 GB clears it by only 0.59 GB — not enough for an image to expand, boot
and write. The pipeline reports the numbers and lets the reading be honest rather
than declaring victory on a threshold it barely meets.
