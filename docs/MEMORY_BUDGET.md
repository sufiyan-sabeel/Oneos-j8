# Memory budget — 4 GB, one framework or two

The model is executable: `python3 tools/mem_budget.py`. Every figure is an
**estimate with a stated basis**, not a measurement. Nothing here was read off
the phone.

## Method

- Nominal RAM 4096 MB.
- Reserved for kernel image, modem/ADSP firmware and the GPU carve-out on
  msm8953: 420 MB. On this class of device the reserved region is large because
  the modem and GPU share the same physical RAM.
- Usable by userspace: **3676 MB**.
- zram is counted separately and deliberately not added to usable RAM: it is
  compressed swap, so using it costs CPU.

Process figures are typical Android 10 resident-set estimates. One UI 2.0
carries Samsung services on top of AOSP, which is why the host column is larger
than the guest column.

## A. Flashed ROM — one framework

| Item | MB |
|---|---|
| A single Android 10 framework (system_server, zygote, SurfaceFlinger, HALs, SystemUI, launcher, typical user apps) | 1780 |
| **Headroom** | **~1896** |

This is the phone's shipping configuration. One UI 2.0 on 4 GB is not an
experiment — Samsung sold it that way. A GSI or a light community ROM uses
similar or less.

**Verdict: comfortable.**

## B. Container — two frameworks at once

| Host (One UI 2.0, backgrounded) | MB |
|---|---|
| system_server | 320 |
| zygote | 90 |
| SurfaceFlinger | 70 |
| vendor HALs (camera, audio, display, sensors, RIL) | 180 |
| Samsung services (Knox, Bixby, OneConnect, SecIMS) | 260 |
| launcher + SystemUI | 190 |
| user apps, light use | 450 |
| kernel + slab + non-reclaimable page cache | 220 |
| **subtotal** | **1780** |

| Guest (AOSP 10, 32-bit) | MB |
|---|---|
| system_server | 260 |
| zygote | 70 |
| second SurfaceFlinger | 60 |
| guest servicemanager / netd / installd / keystore | 110 |
| guest SystemUI + launcher | 150 |
| guest HAL bridges | 90 |
| **subtotal** | **740** |

| Container overhead | MB |
|---|---|
| second framework's ART structures in RAM | 120 |
| binder proxy / bridge daemons | 40 |
| double page cache for two `/system` trees | 180 |
| **subtotal** | **340** |

| Scenario | Demand | Usable | Margin |
|---|---|---|---|
| host live (One UI fully running) | 2860 ± 715 | 3676 | +816 |
| host frozen (zygote stopped, apps killed) | 1970 | 3676 | +1706 |

**Verdict, host live: undetermined.** The margin (+816 MB) sits inside the
±25 % error band of these estimates (±715 MB). Arithmetic cannot settle it; it
needs `MemAvailable` measured on the phone while One UI is idle, which is why
the probe collects `/proc/meminfo`.

**Verdict, host frozen: comfortable**, ~1.7 GB of headroom. This is the OneOS
design — the host zygote is stopped and the guest owns the screen — and it is
the only configuration where the budget is not marginal.

## C. Why memory is not the deciding constraint

It would be easy to write "4 GB is too little, therefore no". That is not what
the numbers say:

1. With the host frozen, two frameworks fit with room to spare.
2. The worst case is recoverable through zram, at the cost of CPU on a
   Cortex-A53 — slow, not impossible.
3. The container family is blocked by **binder**, which no amount of RAM fixes.
   See `J8_RUNTIME_ARCHITECTURE.md` §1.

So memory is a **secondary** constraint: it would shape how a working design is
tuned (aggressive freezing, no GApps in the guest, one user at a time), not
whether the design can exist.

## D. What would settle it

On the phone, with One UI idle and no apps open:

```sh
adb shell cat /proc/meminfo | head -5     # MemTotal, MemAvailable
adb shell dumpsys meminfo | head -40      # per-process PSS, top consumers
```

Replace the host column with the measured PSS values and re-run
`tools/mem_budget.py`. Until then, treat the numbers above as a model, not a
result.
