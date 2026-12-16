# OneOS J8 Diagnostic

A read-only diagnostic for the Samsung Galaxy J8 (SM-J810G) that reports which
**OneOS compatibility gates** pass, warn, block or cannot be determined on a
given device.

## What this app is

- A device inspector. It reads build properties, ABI lists, memory, storage,
  binder devices and root-manager markers, evaluates 14 gates, and shows the
  result with a verdict (`NOT PORTABLE`, `CONDITIONAL` or `PORTABLE`).
- Installable on Android 10 (API 29) and newer.
- Read-only. It sets no property, mounts nothing, starts no service, requests no
  permission, and asks for no root.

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

## Known limitations

- Some facts are hidden from unprivileged apps by SELinux. Where that happens the
  gate reports **UNKNOWN** or notes that a value was "not visible", and that is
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

## Signing

The `-debug` APK is signed with the standard Android debug key, which is
installable and verifiable but not suitable for distribution. Release APKs are
signed only when the repository has a signing keystore configured; otherwise the
release asset is published with `-unsigned` in its name rather than pretending to
be signed.
