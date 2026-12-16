# Test report

Date: 2026-12-16. Host: Debian 12 sandbox, Python 3.12, no Android SDK, no NDK,
no C compiler, **no phone connected**.

This report separates what was actually executed from what was only inspected.
Nothing in the "not run" section is claimed as a result.

---

## 1. Executed

### 1.1 Upstream repository inspection

`git clone --depth 1 https://github.com/fahadalijaved/OneOS.git` — succeeded.
Full tree read: `README.md`, `switcher/README.md`, `docs/app/compat-safety-logs.md`,
`docs/guest-runtime.md`, `docs/devices.json`, `docs/devices.md`,
`docs/compatibility.md`, `app-android/**/build.gradle.kts`,
`gradle-wrapper.properties`, `app-android/app/src/full/assets/root/oneos_root.sh`,
`switcher/native/build.sh`, `switcher/native/zygote_launcher.c`,
`switcher/assets/guest_start.sh`, `guest_prepare.sh`, `guest_props.sh`,
`app-android/app/src/main/assets/probe/{probe.sh,commands.list}`.

Every file:line citation in `docs/UPSTREAM_AUDIT.md` and
`docs/COMPATIBILITY_MATRIX.md` was read from the clone at that path.

### 1.2 Gate evaluation

```
python3 tools/j8_gates.py
```

Result: **exit 2, verdict NOT PORTABLE.** 1 ok, 2 warn, 9 block, 1 unknown.
Six structural blockers (host SDK, bitness, `/system/lib64`, `app_process64`,
arm64 guest ABI, no API 29 image), two patchable (app `minSdk`, installd ABI),
one setup (no root manager). Kernel features pass.

### 1.3 Unit tests

```
python3 devices/samsung/j8/tests/test_profile.py
```

Result: **Ran 21 tests — OK.** Coverage:

| Group | Tests | What they prove |
|---|---|---|
| Profile | 5 | identity, every fact has a confidence and a source, verified facts are not contradicted, no guest image is claimed that does not exist |
| Gates | 7 | all 13 gates evaluated; J8 verdict is NOT PORTABLE; the six structural blockers are the bitness/SDK ones; **kernel features are not blamed**; a synthetic supported phone returns PORTABLE (the evaluator is not rigged to fail); unmeasured free space is UNKNOWN, not OK |
| Probe | 4 | POSIX syntax; refuses a non-Android host with exit 4; **runs end to end against a simulated Android 10 host** and reports 4 blocking gates; contains no write command |
| commands.list | 5 | every entry matches the upstream probe grammar; ids unique; timeouts sane; commands use double quotes only; no write commands |

### 1.4 Simulated-device probe run

The probe was executed with a stub `getprop`/`getenforce`/`service` reporting the
J8's documented values (SDK 29, `abilist64` empty, no `/system/lib64`, One UI
2.0). It completed with exit 0, produced all ten sections, and printed:

```
  host SDK is 36 or 37                     BLOCK 29
  64-bit userspace                         BLOCK abilist64 empty
  /system/lib64 exists                     BLOCK no
  OneOS app minSdk 31 installs             BLOCK host API 29
  kernel pivot_root + mnt ns               PASS  see section 5
  RESULT: 4 blocking gate(s) found.
```

This proves the probe's logic and its tolerance of a 32-bit host. It does **not**
prove anything about the real phone: the values were supplied by a stub.

### 1.5 Shell syntax

`sh -n` and `dash -n` pass on `j8_probe.sh`, `build.sh`, `verify.sh`.

### 1.6 Aggregate

```
sh devices/samsung/j8/verify.sh
→ verify: all host-side checks passed
```

---

## 2. Not run, and why

| Item | Status | Reason |
|---|---|---|
| Probe on the physical SM-J810G | **not run** | No device attached to this environment. |
| `j8_hostcheck` compiled | **not run** | No C compiler and no NDK here. `verify.sh` checks brace balance only. |
| Upstream OneOS built | **not run** | Needs Android SDK + compileSdk 37 platform + NDK + the OneOS signing key. |
| Upstream test suites | **not run** | Same reason. |
| Emulator tests | **not run** | Needs an Android SDK and system images. |
| Any OneOS session, on any phone | **not run** | Requires a supported phone and a rooted One UI 16/17 host. |
| Guest image staging | **not run** | No API 29 image exists to stage. |

No test result in this package was inferred, estimated or carried over from
another device.

---

## 3. What the passing checks do and do not mean

**They mean:** the audit's reading of upstream is encoded and executable, the
gate logic is correct (it accepts a supported phone and rejects the J8 for the
right reasons), and the probe is syntactically valid, read-only, and behaves
correctly against a simulated Android 10 host.

**They do not mean:** that OneOS was made to run on the J8. It was not, and the
gate analysis says it cannot be without authoring a 32-bit API 29 guest family.

---

## 4. Physical-device test plan (for when the phone is available)

Ordered so nothing irreversible happens early. Every step is read-only until
step 6, which is a decision point, not an action.

1. `adb devices` — confirm the phone is visible.
2. `adb shell getprop ro.build.version.sdk` — expect `29`.
3. `adb shell getprop ro.product.cpu.abilist64` — expect empty. **If this is
   non-empty, the entire bitness analysis in this package is wrong and must be
   redone before anything else.**
4. Run `j8_probe.sh`; record the output as the measured column of
   `docs/J8_DEVICE_COMPATIBILITY.md` §2.
5. Fill `freeDataBytes` and `rooted`/`rootManager` in `device.json` and re-run
   `tools/j8_gates.py`. The verdict must stay NOT PORTABLE; if it changes, the
   change is a finding and needs explaining, not accepting.
6. Only then consider the alternatives in `docs/PORTING_ROADMAP.md` §D — each of
   which involves a bootloader unlock or a flashed ROM, and none of which is a
   OneOS port.

Steps 1-5 change nothing on the phone. Step 6 does, and needs your explicit
decision first.
