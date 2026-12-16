# OneOS J8 Diagnostic 0.3.0

A read-only diagnostic for the Samsung Galaxy J8 (SM-J810G) that reports which
**OneOS compatibility gates** pass, warn, block or cannot be determined on a
given device — and explains every one of them.

## What this app is

- A device inspector. It reads build properties, ABI lists, ELF headers, memory,
  storage, binder devices, kernel features and root-manager markers, evaluates
  14 gates, and shows the result with a verdict.
- A teacher. Every gate carries an explanation of what the requirement is, why
  OneOS needs it, and what would have to change for this device to meet it.
- Installable on Android 10 (API 29) and newer, on any CPU architecture.
- Read-only. It sets no property, mounts nothing, starts no service, requests no
  permission, and asks for no root. The native probe's namespace calls run in a
  forked child that exits immediately.

## What is new in 0.3.0

- A **native capability probe** (`libj8probe.so`, armv7 and arm64) that asks the
  kernel directly whether a mount namespace, a user namespace, binder access, a
  loop device or KVM are available — and reports the errno when they are not.
- A **guest environment manager**: an eight-step precondition pipeline with
  Start/Stop, a resource monitor, a diagnostic log and an exportable report. It
  stops at the first blocker and names it. It never simulates a boot.
- The device profile now records **measured** values from a real run on the
  phone: 3.46 GB RAM, 1.01 GB free, 2.09 GB free storage, no root.

## What was new in 0.2.0

- A dashboard: verdict, state counts, a legend, at-a-glance facts, and the gates
  with their explanations.
- Detailed ARM architecture detection, including bitness read from the ELF
  headers of `app_process32/64` rather than only from properties.
- Binder and kernel diagnostics: node counts, binderfs, namespaces, pivot_root,
  loop devices, cgroup v2, and a binderfs verdict derived from the kernel version.
- An HTML report alongside the TXT one. Both are printable and both say what
  this app is not.
- A device information screen.
- Four states, clearly distinguished: **VERIFIED**, **CAUTION**, **BLOCKED**,
  **UNKNOWN**.

## What this app is not

- **It is not OneOS.** It does not contain, run, boot, download or simulate the
  OneOS runtime, a guest Android system, or any privileged installer.
- **It cannot make a device compatible.** It reports what it finds.
- **It is not an installer.** Nothing on the device is modified.

## Install

```sh
adb install -r OneOS-J8-Diagnostic-debug.apk
```

Or copy the APK to the phone and open it. On Android 10 you will need to allow
"Install unknown apps" for the app you open it from.

## Reading the result

| State | Meaning |
|---|---|
| VERIFIED | measured on this device, and it passes |
| CAUTION | measured, and it is a risk rather than a stop |
| BLOCKED | measured, and OneOS cannot proceed past it |
| UNKNOWN | not measurable without root, so nothing is claimed |

A verdict of `NOT PORTABLE` means at least one gate is BLOCKED. It is a statement
about these gates, not about the phone.

## Known limitations

- Some facts are hidden from unprivileged apps by SELinux. Where that happens the
  gate reports UNKNOWN or notes that a value was "not visible", and that is
  reported as exactly that — never as absent, and never as passing.
- The app cannot test root-only behaviour, so the root gate reports whether a
  root manager's directory exists, not whether `su` works.
- Memory and storage figures come from the framework (`ActivityManager`,
  `StatFs`), so they reflect the device's own accounting, not a model.
- `NOT PORTABLE` is a statement about the OneOS runtime's gates. It is not a
  statement that the phone is broken, old, or useless. The repository's
  `docs/FINAL_FEASIBILITY.md` describes what does work on this hardware.

## Verify the download

```sh
sha256sum -c SHA256SUMS.txt
```

The build report attached to each release lists the signature, package id,
`minSdk`, `targetSdk` and ABI checks that ran before the artifact was published.

## Signing

The `-debug` APK is signed with the standard Android debug key: installable and
verifiable, not suitable for distribution. A `-release.apk` appears only when
the repository has a signing keystore configured in its secrets; without one, the
release asset is published with `-unsigned` in its name rather than pretending to
be signed.
