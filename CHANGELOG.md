# Changelog

## 0.3.0

The device was measured on hardware, and the app grew a native capability probe
and a guest environment manager. Every 0.2.0 feature is still here.

### Added

- **Native capability probe** — `libj8probe.so`, built for **armeabi-v7a** and
  **arm64-v8a**. It attempts the operations a guest runtime would need and
  reports the kernel's real answer: `unshare(CLONE_NEWNS)`,
  `unshare(CLONE_NEWUSER)`, `open("/dev/binder")` + `BINDER_VERSION`,
  `/dev/loop-control`, `/dev/kvm`, `exec`, `statvfs`. Namespace calls run in a
  forked child that exits immediately; nothing is mounted, written or deleted.
- **Guest environment manager** — an eight-step precondition pipeline with
  Start/Stop, a live resource monitor, a timestamped diagnostic log and its own
  exportable report. It stops at the first blocking step and names it. It does
  not boot anything, and says so on the screen.
- **Measured device profile** — the owner's diagnostic run is recorded in
  `devices/samsung/j8/device.json` with `confidence: "measured"`: 3.46 GB RAM,
  1.01 GB free, 2.09 GB free storage, no root. `free_data` moved from UNKNOWN to
  BLOCKED with a real number, and `ram` now reports the measured total.
- **Eight research documents** — technology research, ARM32 compatibility, guest
  images, runtime architecture, rootless vs rooted, resource budget, test
  results, and the final feasibility assessment.

### Changed

- CI consolidated into `.github/workflows/build.yml` (replacing
  `build-j8-apk.yml`), now installing **NDK 26.1.10909125** and asserting that
  both ABIs are in the APK before publishing.
- `scripts/build_apk_nogradle.sh` compiles and packages the native probe, so a
  local build matches CI.
- The gate table now refuses to pass a profile where any gate is still
  unmeasured; CI fails if `UNKNOWN` survives on the measured device.

### Fixed

- `tools/j8_gates.py` reported the nominal 4 GB RAM instead of the measured
  3.46 GB.

### Not changed

- The app still does not run, boot, install or simulate OneOS or any guest
  Android system, and still requests no permission and no root.

## 0.2.0

The diagnostic grew a dashboard, three deep diagnostics, per-gate explanations
and two report formats. Nothing was removed: every gate, check and test from
0.1.0 is still here and still passes.

### Added

- **Dashboard.** Verdict first, then the four states as labelled counts, a
  legend explaining what each state means, an at-a-glance card, and the gates
  listed individually with their explanations behind a tap.
- **ARM architecture detection.** ABI lists (32 and 64), `/system/lib64`,
  `/vendor/lib64`, `app_process32/64`, `dex2oat64`, CPU part ids decoded to core
  names (Cortex-A53 and friends), CPU features, SIMD/crypto flags, Treble and
  VNDK. Bitness is read from **ELF headers** (`e_ident[EI_CLASS]`,
  `e_machine`) as well as from properties, so the answer does not depend on a
  property being honest.
- **Binder diagnostics.** Node count and names, `binderfs` control device,
  hwbinder/vndbinder, whether a spare context is possible, and the reason it
  matters (a context has exactly one service manager; binderfs is Linux 5.0+).
- **Kernel diagnostics.** Release string parsed to major.minor, mount and pid
  namespaces, pivot_root, loop control, cgroup v2, `/proc/config.gz`, `/dev/kvm`,
  and a binderfs verdict derived from the kernel version rather than assumed.
- **An explanation for all 14 gates.** Each says what the requirement is, why
  OneOS needs it, and what would have to change. `scripts/check_gate_parity.py`
  now fails the build if any gate's explanation is missing or shorter than 120
  characters.
- **HTML report.** Self-contained, printable, dark-themed, with a state pill on
  every gate and the full explanation text. All device values are HTML-escaped;
  a test asserts nothing is appended raw.
- **Device information screen.** Identity, memory and storage, the three deep
  diagnostics in full, root status, and every property read.
- **Standalone API 29 install test.** `.github/workflows/emulator-api29.yml`
  builds the APK, boots an API 29 emulator, installs it, launches both screens,
  and fails on a missing process or a fatal exception. It is dispatch-only and
  does not gate pushes.
- **Source and workflow tests.** `tests/` holds 32 tests over the Java sources
  and the workflow YAML: gate explanations, state labels, HTML escaping, the
  no-anonymous-class rule, the signing secrets, the release-on-tag rule, and the
  standalone emulator workflow.

### Changed

- The four verdicts are now labelled **VERIFIED / CAUTION / BLOCKED / UNKNOWN**
  instead of PASS / WARN / BLOCK / UNKNOWN. `tools/j8_gates.py` prints the same
  labels, so a CLI run and a screen read the same.
- APK manifest and signature verification is part of every build, not an
  optional step: the workflow fails if the signature does not verify, if the
  package id is not `com.oneos.j8.diagnostic`, if `minSdk` is not 29, or if the
  APK would not install on the J8 by ABI rules.
- Release signing reads a keystore from repository secrets. With no secret the
  release APK stays unsigned and is named so.

### Fixed

- Anonymous `View.OnClickListener` classes tripped an internal error in
  build-tools 34's d8; they are lambdas now.
- Multi-line string continuations in the gate table were missing their `+`
  operators and did not compile.

### Not changed

- The app still does not run, boot, install or simulate OneOS, and still requests
  no permission and no root. That is the point of it.

## 0.1.0

First release: the 14 gates, TXT report export, `minSdk 29`, no dependencies,
built and verified in CI, published with checksums.
