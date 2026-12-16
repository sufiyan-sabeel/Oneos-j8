#!/usr/bin/env python3
"""Would this APK install on a Galaxy J8 (SM-J810G)?

The J8 is a 32-bit-userspace device: `ro.product.cpu.abilist` is
`armeabi-v7a,armeabi` and there is no `/system/lib64`. Android refuses an APK
that ships native code for no supported ABI (`INSTALL_FAILED_NO_MATCHING_ABIS`),
which is the rule that stops AndVM (arm64-v8a only) from installing.

This applies that rule, and reports the SDK levels when aapt2 is available.

Usage:
    python3 tools/apk_vs_j8.py <apk> [more.apk ...]

Exit 0 when every APK would install, 1 when one would not, 3 on bad input.
"""

from __future__ import annotations

import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

# What the device reports (devices/samsung/j8/device.json).
J8_ABILIST = ("armeabi-v7a", "armeabi")
J8_ABILIST64 = ""
J8_SDK = 29

OK = "OK"
BLOCK = "BLOCK"
UNKNOWN = "UNKNOWN"


def abis_in(apk: Path) -> list[str]:
    """ABI directories that actually contain a .so file."""
    found: set[str] = set()
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if name.startswith("lib/") and name.endswith(".so"):
                parts = name.split("/")
                if len(parts) >= 3:
                    found.add(parts[1])
    return sorted(found)


def badging(apk: Path) -> dict[str, str] | None:
    """Package and SDK levels, if aapt2 is available."""
    aapt2 = shutil.which("aapt2")
    if aapt2 is None:
        for base in (Path("/scratch/work/tools-sdk/sdk/build-tools"),):
            if base.is_dir():
                cands = sorted(base.glob("*/aapt2"))
                if cands:
                    aapt2 = str(cands[-1])
                    break
    if aapt2 is None:
        return None
    try:
        out = subprocess.run([aapt2, "dump", "badging", str(apk)],
                             capture_output=True, text=True, timeout=120).stdout
    except (OSError, subprocess.SubprocessError):
        return None
    facts: dict[str, str] = {}
    m = re.search(r"^package: name='([^']*)'", out, re.M)
    if m:
        facts["package"] = m.group(1)
    m = re.search(r"^sdkVersion:'(\d+)'", out, re.M)
    if m:
        facts["minSdk"] = m.group(1)
    m = re.search(r"^targetSdkVersion:'(\d+)'", out, re.M)
    if m:
        facts["targetSdk"] = m.group(1)
    m = re.search(r"^versionName='([^']*)'", out, re.M)
    if m:
        facts["versionName"] = m.group(1)
    return facts


def evaluate(apk: Path) -> list[tuple[str, str, str]]:
    """(check, verdict, detail) rows."""
    rows: list[tuple[str, str, str]] = []

    libs = abis_in(apk)
    if not libs:
        rows.append(("abi", OK, "no native libraries: installs on any ABI"))
    else:
        supported = [a for a in libs if a in J8_ABILIST]
        if supported:
            rows.append(("abi", OK, f"ships {', '.join(supported)}, which the J8 supports"))
        else:
            rows.append((
                "abi", BLOCK,
                f"ships only {', '.join(libs)}; the J8 supports "
                f"{', '.join(J8_ABILIST)} -> INSTALL_FAILED_NO_MATCHING_ABIS",
            ))

    facts = badging(apk)
    if facts is None:
        rows.append(("sdk", UNKNOWN, "aapt2 not available: SDK levels not read"))
        return rows

    if "package" in facts:
        rows.append(("package", OK, facts["package"] + " " + facts.get("versionName", "")))

    minsdk = facts.get("minSdk")
    if minsdk is None:
        rows.append(("sdk", UNKNOWN, "minSdk not found in the manifest"))
    elif int(minsdk) <= J8_SDK:
        rows.append(("sdk", OK, f"minSdk {minsdk} <= {J8_SDK}: installs on Android 10"))
    else:
        rows.append(("sdk", BLOCK, f"minSdk {minsdk} > {J8_SDK}: will not install on Android 10"))

    if "targetSdk" in facts:
        rows.append(("targetSdk", OK, facts["targetSdk"]))
    return rows


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__, file=sys.stderr)
        return 3

    worst = 0
    for arg in argv[1:]:
        apk = Path(arg)
        print(f"\n== {apk}")
        if not apk.is_file():
            print(f"  {BLOCK:<5}  file not found")
            worst = 1
            continue
        if not zipfile.is_zipfile(apk):
            print(f"  {BLOCK:<5}  not a zip / not an APK")
            worst = 1
            continue

        rows = evaluate(apk)
        for check, verdict, detail in rows:
            print(f"  {verdict:<5}  {check:<10} {detail}")

        blocks = [r for r in rows if r[1] == BLOCK]
        if blocks:
            print("  -> WOULD NOT INSTALL on SM-J810G")
            worst = 1
        else:
            print("  -> would install on SM-J810G")

    return worst


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
