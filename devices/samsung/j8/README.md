# devices/samsung/j8 — Galaxy J8 (SM-J810G) profile

Status: **BLOCKED**. This profile exists so the incompatibility is documented,
machine-readable and re-checkable — not because OneOS can run on this phone.

```
model      SM-J810G
codename   j8y18lte
SoC        Qualcomm msm8953 / SDM450 (Snapdragon 450)
Android    10 (API 29), One UI 2.0, kernel 3.18.124
userspace  32-bit only (Treble arm_binder64)
verdict    NOT PORTABLE
```

## Why

OneOS needs a host that is **Android 16 or 17** with a **64-bit userspace**.
The J8 is Android 10 with a 32-bit-only userspace. It fails both requirements,
independently and fatally. See `../../docs/COMPATIBILITY_MATRIX.md`.

## Contents

| Path | What it is |
|---|---|
| `device.json` | The profile: every fact with a confidence level (`verified` / `assumed` / `unknown`) and a source |
| `config/` | The gate expectations in one place |
| `probes/j8_probe.sh` | Read-only, unrooted compatibility probe — run it on the phone |
| `probes/commands.list` | The same checks in upstream's probe grammar, for when root exists |
| `native/j8_hostcheck.c` | The bitness gate as a binary, buildable for armv7 and arm64 |
| `native/build.sh` | Builds both ABIs with an NDK |
| `patches/README.md` | Honest inventory of what a 32-bit API 29 port would require |
| `tests/test_profile.py` | 21 host-side tests |
| `verify.sh` | Runs everything above |

## Use

```sh
sh verify.sh                                     # host-side, no phone needed
python3 ../../../tools/j8_gates.py               # gate table and verdict

# on the phone, unrooted:
adb shell sh probes/j8_probe.sh > j8-probe.txt
```

## Reading the profile

`device.json` separates three kinds of fact on purpose:

- `verified` — from public firmware metadata or a public device tree;
- `assumed` — believed, not read off this unit;
- `unknown` — must be measured, and the probe measures it.

No row is marked `measured` yet. When you run the probe, promote the rows you
read and change nothing else; the gate verdict should not move.
