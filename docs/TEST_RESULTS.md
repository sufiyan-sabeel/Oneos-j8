# Test results — v0.3.0

Date: 2026-12-16. Environment: Debian 12 sandbox, JDK 21, Android SDK platform 34,
build-tools 34.0.0, NDK 26.1.10909125. **No phone attached.**

Separated, as the mission asks, into static analysis, host-side tests, emulator
tests and physical-device tests.

---

## 1. Static analysis and host-side tests — run here, passed

| Check | Command | Result |
|---|---|---|
| Gate evaluation on the measured profile | `python3 tools/j8_gates.py` | exit 2 — `NOT PORTABLE`, 10 blocked, 2 caution, 1 verified, 0 unknown |
| Gate parity and explanations | `python3 scripts/check_gate_parity.py` | 14 gates, all explained, shortest explanation 269 chars |
| Device profile tests | `python3 devices/samsung/j8/tests/test_profile.py` | **25 tests OK** |
| App and workflow source tests | `python3 -m unittest discover -s tests` | **44 tests OK** |
| Memory budget model | `python3 tools/mem_budget.py` | runs, states memory is secondary |
| Host-side checks | `sh devices/samsung/j8/verify.sh` | all checks passed |
| Java compile, all sources | `javac --release 11 -Xlint:all` | clean |
| **Native probe, armv7a** | `armv7a-linux-androideabi29-clang -Wall -Wextra -Werror` | **compiles**, 6,996-byte `.so` |
| **Native probe, arm64** | `aarch64-linux-android29-clang -Wall -Wextra -Werror` | **compiles**, 8,840-byte `.so` |
| APK assembled locally (no Gradle) | `sh scripts/build_apk_nogradle.sh` | 53,945-byte APK, both ABIs packaged |
| APK manifest and signature | `sh scripts/verify_apk.sh` | all checks passed |
| J8 install rule | `python3 tools/apk_vs_j8.py` | would install (has `armeabi-v7a`) |
| Workflow shell blocks | `bash -n` on all 26 blocks | 0 syntax errors |

### What the new tests cover

| Area | Tests | What they assert |
|---|---|---|
| Gate explanations | 3 | 14 gates; every explanation ≥ 120 chars; the constructor cannot be called without one |
| States | 3 | four states exist and are documented; no enum (the d8 constraint) |
| Reports | 5 | TXT and HTML builders; all five HTML entities escaped; no device value appended unescaped; disclaimer in both; no claim to run OneOS |
| ARM/binder/kernel | 6 | ELF reader checks the magic and both machine types; CPU part decoding; binder section explains the single context; kernel section tests the binderfs threshold |
| UI | 5 | device-info screen registered and non-exported; both exports offered; no anonymous inner classes; no permissions; version is 0.3.0 |
| Workflows | 7 | triggers, jobs, JDK 21, the four signing secrets, manifest+signature verification, release only on tags, standalone emulator workflow has no `needs` and no push trigger |
| Config | 2 | gate config is valid and says NOT PORTABLE; artifact names consistent |

---

## 2. Physical-device tests — partially run

The owner ran the **v0.2.0** diagnostic on the SM-J810G and reported:

| Reading | Value |
|---|---|
| Android / API | 10 / 29 |
| One UI | 2.0 |
| Platform | msm8953 |
| Userspace / primary ABI | ARM32 / `armeabi-v7a` |
| Kernel | 3.18.124 |
| Total RAM | 3.46 GB |
| Available RAM | 1.01 GB |
| Available storage | 2.09 GB |
| Root | not installed |
| Bootloader | stock |

These are recorded in `devices/samsung/j8/device.json` with `confidence:
"measured"` and the date, and they changed two gate results: `free_data` moved
from UNKNOWN to BLOCKED with a real number, and `ram` now reports 3.46 GB instead
of the nominal 4 GB.

**Not yet run on the device:** the v0.3.0 APK, the native probe
(`libj8probe.so`), and the guest-manager pipeline. The probe's syscall results —
particularly `unshare(CLONE_NEWNS)` and `unshare(CLONE_NEWUSER)` — are the most
valuable measurements still outstanding, because they convert two inferred
"blocked" results into measured ones.

---

## 3. Emulator tests — not run

`emulator-api29.yml` exists and is dispatch-only. It was **not executed**, for two
reasons:

1. The GitHub token available here lacks `actions:write`, so the workflow cannot
   be dispatched from this environment (`403`).
2. The previous attempt at an API 29 AVD on a shared runner hung for 40 minutes
   without completing boot, so first-run success is unknown.

What was verified instead: both workflow files parse, and all 26 `run:` blocks
pass `bash -n`.

---

## 4. What was NOT tested, and is not claimed

| Item | Status |
|---|---|
| A guest Android booting | **not tested — no guest exists** |
| Guest image staging | not tested — no image exists for this device |
| Binder compatibility with a real second context | not tested — the kernel has one context |
| Memory consumption of a running guest | not measured — nothing to run |
| Thermal behaviour under a guest | not measured |
| The app on the physical phone at v0.3.0 | not run |

No result in this document was inferred, estimated or copied from another
device. Where a number is an estimate, the document that contains it says so.

---

## 5. Reproducing

```sh
# everything that needs no device
sh devices/samsung/j8/verify.sh
python3 tools/j8_gates.py
python3 -m unittest discover -s tests
python3 devices/samsung/j8/tests/test_profile.py

# native probe, both ABIs
ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/26.1.10909125 \
  sh scripts/build_apk_nogradle.sh

# APK checks
sh scripts/verify_apk.sh dist-nogradle/OneOS-J8-Diagnostic-debug.apk \
   "$ANDROID_HOME/build-tools/34.0.0"
python3 tools/apk_vs_j8.py dist-nogradle/OneOS-J8-Diagnostic-debug.apk
```
