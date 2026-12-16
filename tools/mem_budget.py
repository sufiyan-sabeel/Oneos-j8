#!/usr/bin/env python3
"""Memory budget model for running a second Android on a 4 GB phone.

Every number here is an ESTIMATE with a stated basis, not a measurement. The
model's job is to show whether the sum fits, and by how much it misses, so the
answer is not a guess dressed up as a figure.

Run:  python3 tools/mem_budget.py
"""

from __future__ import annotations

import sys

MB = 1024 * 1024

# Resident (PSS) estimates for Android 10 / API 29 processes, in MB.
# Basis: typical AOSP + vendor Android 10 phone images. A Samsung One UI 2.0
# build carries more than AOSP (Samsung services), which is why the host column
# is higher than the guest column.
HOST_ONE_UI_2 = {
    "system_server": 320,
    "zygote": 90,
    "surfaceflinger": 70,
    "vendor HALs (camera, audio, display, sensors, ril)": 180,
    "samsung services (knox, bixby, oneconnect, secims)": 260,
    "launcher + systemui": 190,
    "user apps (typical light use)": 450,
    "kernel + slab + page cache (non-reclaimable share)": 220,
}

GUEST_AOSP_10 = {
    "system_server": 260,
    "zygote (32-bit)": 70,
    "surfaceflinger (second instance)": 60,
    "guest servicemanager / netd / installd / keystore": 110,
    "guest systemui + launcher": 150,
    "guest HAL bridges": 90,
}

# Overheads that exist only in the container approach.
CONTAINER_OVERHEAD = {
    "second framework's ART/dalvik-cache in RAM": 120,
    "binder proxy / bridge daemons": 40,
    "double page cache for two /system trees": 180,
}

PHONE_RAM_MB = 4 * 1024          # 4096 MB nominal
RESERVED_MB = 420                # kernel image, modem/ADSP carve-outs, GPU carve-out on msm8953
SWAP_ZRAM_MB = 1024              # zram default on this class of device, compressed


def total(d: dict[str, int]) -> int:
    return sum(d.values())


def report() -> int:
    usable = PHONE_RAM_MB - RESERVED_MB
    host = total(HOST_ONE_UI_2)
    guest = total(GUEST_AOSP_10)
    overhead = total(CONTAINER_OVERHEAD)

    print("J8 memory budget (estimates, MB)")
    print("=" * 62)
    print(f"nominal RAM                     {PHONE_RAM_MB:>7}")
    print(f"reserved (kernel/modem/GPU)     {RESERVED_MB:>7}")
    print(f"usable by userspace             {usable:>7}")
    print(f"zram (compressed, not real RAM) {SWAP_ZRAM_MB:>7}")
    print()

    print("A. Flashed ROM — one framework")
    print("-" * 62)
    print(f"  a single Android 10 framework {host:>7}")
    print(f"  headroom                     {usable - host:>7}")
    print(f"  verdict: {'fits' if host < usable else 'does not fit'}")
    print("  note: this is what the phone ships with; One UI 2.0 on 4 GB is a")
    print("        shipping configuration, not an experiment.")
    print()

    print("B. Container — two frameworks at once")
    print("-" * 62)
    print("  host (One UI 2.0, mostly backgrounded):")
    for k, v in HOST_ONE_UI_2.items():
        print(f"    {k:<52}{v:>6}")
    print(f"    {'subtotal':<52}{host:>6}")
    print("  guest (AOSP 10, 32-bit):")
    for k, v in GUEST_AOSP_10.items():
        print(f"    {k:<52}{v:>6}")
    print(f"    {'subtotal':<52}{guest:>6}")
    print("  container overhead:")
    for k, v in CONTAINER_OVERHEAD.items():
        print(f"    {k:<52}{v:>6}")
    print(f"    {'subtotal':<52}{overhead:>6}")
    need = host + guest + overhead
    frozen = host // 2 + guest + overhead
    band = int(need * 0.25)  # these are estimates; +/-25% is honest
    print()
    print(f"  total demand (host live)     {need:>7}  (+/- {band})")
    print(f"  total demand (host frozen)   {frozen:>7}")
    print(f"  usable                       {usable:>7}")
    print(f"  margin, host live            {usable - need:>7}")
    print(f"  margin, host frozen          {usable - frozen:>7}")
    print()
    if abs(usable - need) < band:
        print("  verdict, host live: UNDETERMINED - the margin is inside the error")
        print("  band of these estimates. It cannot be settled by arithmetic;")
        print("  it needs MemAvailable measured on the phone.")
    elif need <= usable:
        print("  verdict, host live: fits on paper")
    else:
        print("  verdict, host live: does not fit")
    print()
    print("  verdict, host frozen: fits, with roughly "
          f"{(usable - frozen) / 1024:.1f} GB of headroom.")
    print("  'Frozen' is what a container runtime must do: stop One UI's zygote")
    print("  and background apps while the guest owns the screen. That is")
    print("  precisely the OneOS design, and it is the only configuration where")
    print("  the memory budget is comfortable.")
    print()
    print("  CONCLUSION: memory is a SECONDARY constraint here, not the deciding")
    print("  one. Even the worst case is recoverable with zram, at the cost of")
    print("  CPU on a Cortex-A53. The deciding constraint is binder - see")
    print("  docs/J8_RUNTIME_ARCHITECTURE.md section 3.")
    return 0


if __name__ == "__main__":
    raise SystemExit(report())
