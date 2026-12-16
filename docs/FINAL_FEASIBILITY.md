# Final feasibility — independent Android guest runtime on the Galaxy J8

## The answer

**An independent Android guest runtime running beside One UI on the Galaxy J8 is
not feasible.** The blocker is not OneOS, not the app, not memory, and not the
32-bit userspace. It is that the kernel provides **one binder context**, and
every Android framework needs to own one.

**A second Android on this phone is feasible** — as a flashed ROM, not a guest.
A matching image class exists publicly for exactly this device's architecture.

Those are two different products. The first is what was asked for. The second is
what the hardware allows. This document says both, plainly.

---

## 1. Why the guest runtime cannot exist here

Android's framework cannot start without a `servicemanager` that owns handle 0
of a binder context. The host already owns it:

> "there can only be a single service manager ... once a service manager has
> grabbed hold of binder devices they cannot be (easily) reused by a second
> service manager." — Christian Brauner, binderfs author [cite:467ef19c]

The fix, binderfs, is a **Linux 5.0** feature [cite:467ef19c],[cite:f2ec677a].
The J8 runs **kernel 3.18.124**. The only alternative is compiling the kernel
with extra binder devices, which means a custom kernel and a flash — outside the
brief's rules and destructive to Knox [cite:f098d21f].

This is the same wall Anbox, Waydroid and redroid all hit. It is not a
limitation of any one project.

**Consequence:** no container-style runtime, however cleverly written, can boot
an Android framework on this phone without a kernel change.

---

## 2. What the four paths actually deliver

| Path | Second Android framework | Native speed | One UI kept | Root/kernel cost | Verdict |
|---|---|---|---|---|---|
| A. Container beside One UI | intended yes | yes | yes | root **+ kernel change** | **blocked** |
| B. Full VM (QEMU/TCG) | yes | **5–15 %** | yes | root, no kernel change | possible, unusable |
| C. App isolation / Secure Folder | **no** | yes | yes | none | works, but is not a runtime |
| D. Flashed community ROM | yes (the only one) | yes | **no** | unlock only | **recommended** |

Detail: `J8_RUNTIME_ARCHITECTURE.md` for A–D, `MEMORY_BUDGET.md` for why memory
is secondary, `ROOT_REQUIREMENTS.md` for what root does and does not buy.

---

## 3. The correction I owe you

The first report in this package said:

> "Public Android 10 GSIs are arm64-only; 32-bit GSIs stop at Android 9."

**That was wrong.** phhusson's `treble_experimentations` publishes Android 10
images for `arm` and `arm32_binder64` — the J8's exact class — including A-only
builds [cite:3d056513],[cite:e185ab53], and AOSP's own GSI target list includes
`gsi_arm` [cite:93aee7f9].

The corrected statement: **a matching image exists and is downloadable.** What
does not exist is a *container* rootfs for it, and the binder analysis above
would stop that even if one did.

The correction does not change the conclusion. It changes the recommendation
from "nothing can be done" to "path D is real, and here is exactly which image
to look for."

---

## 4. Recommended implementation path

### Step 1 — measure, change nothing (30 minutes)

```sh
adb shell sh devices/samsung/j8/probes/j8_probe.sh > j8-probe.txt
```

Read three things: `ro.product.cpu.abilist64` (expect empty),
`ro.build.version.sdk` (expect 29), `data.available_kb`. If `abilist64` is
**not** empty, the entire analysis here is wrong for your unit and must be redone
before anything else — that single property flips the picture.

Also confirm the SAR layout, because it decides which image variant to use:

```sh
adb shell getprop ro.build.system_root_image
```

### Step 2 — decide whether One UI may be replaced

This is the only real decision. Flashing costs you One UI and Knox (Secure
Folder, Samsung Pay, some banking apps) permanently. If that is unacceptable,
stop at Step 1 and use Secure Folder for a second app environment.

### Step 3 — back up the stock firmware first

Download the exact `SM-J810G` firmware for your CSC **before** unlocking. You
cannot re-download it reliably later, and it is your only road back.

### Step 4 — unlock, install a recovery, flash the matching image

Target class: **`arm32_binder64`**, Android 10, **A-only**, and — because the J8
launched on Android 8.0 and is non-system-as-root — the legacy `ab`-named
variant:

```
system-quack-arm32_binder64-ab-vanilla.img.xz
```

Verify against your own `ro.build.system_root_image` rather than trusting this
line. Keep the vendor partition: the GSI replaces `/system` only, and the J8's
vendor image is what makes the hardware work.

### Step 5 — test in this order

1. Boots to the launcher.
2. Wi-Fi associates.
3. Mobile data and calls.
4. Camera.
5. Thermal behaviour under load.

If it fails at 1, re-flash stock; do not start debugging on a device you cannot
boot.

---

## 5. What I would not build, and why

- **A QEMU/TCG Android VM.** It would take weeks and deliver a phone that boots
  in tens of minutes. Reporting it as "working" would be technically true and
  practically dishonest.
- **A userspace binder virtualiser** (`ptrace` interception of the binder
  driver). Research-grade, and it would have to survive tens of thousands of
  transactions per second from `system_server` on a Cortex-A53.
- **An "OneOS for J8" fork.** The gates are correct; removing them to make the
  app say "compatible" is exactly the failure mode the brief forbids.

---

## 6. Confidence and what would change the answer

| Claim | Confidence | Basis |
|---|---|---|
| Kernel 3.18 has no binderfs | high | binderfs is Linux 5.0+ [cite:467ef19c] |
| One binder context blocks a second servicemanager | high | driver design, stated by the binderfs author [cite:467ef19c] |
| A matching Android 10 image exists | high | release asset list [cite:e185ab53] |
| A GSI would boot on this specific unit | **medium** | GSI class matches; vendor-level compatibility and SAR layout must be verified per unit |
| TCG would be too slow to be useful | medium-high | general TCG performance; not measured on this SoC |
| Memory is secondary, not decisive | medium | model in `MEMORY_BUDGET.md`, ±25 % |

**What would change the conclusion:** a `/dev/binderfs` or additional
`/dev/binder*` device on the device (the probe checks this), or evidence that
`abilist64` is populated on your unit. Either would reopen the container family
and should be investigated before anything else.

---

## 7. Bottom line

The honest recommendation is not "it can't be done". It is:

> The container approach cannot be done on this kernel, for a reason that has
> nothing to do with effort. If you want a second Android on this phone, flash
> a matching `arm32_binder64` Android 10 image and accept the loss of One UI and
> Knox. If you want to keep One UI, Secure Folder already gives you the
> isolation that a container would, without pretending to be a second system.

No device modification was performed, attempted, or recommended without an
explicit decision from you first.
