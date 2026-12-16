# Patches the J8 would need — and why they are not written here

This directory is deliberately empty of `.patch` files. Writing a patch set for
an architecture the port cannot reach would be fabricated work: a patch that
"adds J8 support" to code that cannot run on the J8 is not support.

What follows is the honest inventory of what a 32-bit, API 29 port would have to
change, so the size of the job is visible before anyone starts it.

## 1. Native helpers — rewrite, not patch

`switcher/native/build.sh` builds everything with
`--target=aarch64-linux-android29`. There is no armv7 path.

| Helper | Port difficulty | Why |
|---|---|---|
| `zygote_exec` (`zygote_launcher.c`) | **hard** | Must create the zygote socket pair and exec `app_process32` instead of `app_process64`. The socket/fd contract is the same; the class-path environment and the ART variant are not. |
| `socket_exec` | easy | Plain fd passing. |
| `oneos_essential_key` | easy | Small input-injection helper. |
| `oneos_bpf_ringbuf` | n/a | Only used on the oneui95-on-oneui8 path; a kernel 3.18 device never reaches it. |
| `oneos_btaudio` | hard | Needs `libbinder_ndk.so` at API 31+; the J8 tops out at API 29 and has no AIDL audio HAL. |
| `guest_zygisk*.so`, `guest_root` | **very hard** | Zygisk injection targets 64-bit processes. There is no 32-bit guest process to inject into. |

## 2. Shell layer — mechanical but wide

`guest_prepare.sh`, `guest_start.sh`, `guest_props.sh`, `oneos_switch.sh`,
`bridges.sh`, `return_to_oneui.sh` reference `/system/lib64`, `app_process64`,
`dex2oat64`, `dalvik-cache/arm64`, `lib64` bind mounts and Samsung IMS jars
throughout. Every one of those needs a 32-bit equivalent *and* an API 29
equivalent, because One UI 2.0's service and package names differ from One UI 9.

Estimated: hundreds of sites, each of which fails at runtime rather than at
build time, on a device where a failed session can leave One UI unable to return.

## 3. Framework patches — new derivation required

- `switcher/patches/guest_installd_abi.py` — the `ALLOWED` transaction set is
  the API 36/37 `IInstalld`. API 29's interface differs; the whole remapper has
  to be re-derived from an API 29 `services.jar`.
- `services_patched.jar`, `framework_patched.jar`, telephony jars — built
  against API 36/37 framework internals. For API 29 these are new patches, not
  rebased ones.
- Overlays (35 of them) target One UI 8/9 resources and SESL9 components. One UI
  2.0 has neither.

## 4. The missing piece no patch can supply

There is no armv7 Android 10 guest image, and the guest must be armv7 because
the host has no 64-bit userspace. Public Android 10 GSIs are arm64-only; 32-bit
GSIs stop at Android 9. Producing one means building AOSP 10 for `armv7a`
first — before any of the above matters.

**Conclusion:** this is a from-scratch project of comparable size to OneOS, not
a patch series. See `docs/PORTING_ROADMAP.md` Phase C and D.
