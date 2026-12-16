#!/usr/bin/env python3
"""Evaluate the OneOS host gates against a device profile.

The gate table is a transcription of the checks the OneOS root preflight and
build actually perform. Each gate names the upstream file:line it comes from so
the answer can be re-checked when upstream changes.

Exit codes: 0 all gates pass, 2 at least one BLOCK, 3 bad input.
"""

from __future__ import annotations

import json
import sys
from dataclasses import dataclass
from pathlib import Path

BLOCK = "BLOCK"
WARN = "WARN"
OK = "OK"
UNKNOWN = "UNKNOWN"

# What the app shows for each verdict, so a CLI run and a screen agree.
STATE = {OK: "VERIFIED", WARN: "CAUTION", BLOCK: "BLOCKED", UNKNOWN: "UNKNOWN"}


@dataclass(frozen=True)
class Gate:
    id: str
    area: str
    requirement: str
    source: str
    severity: str  # what a failure means: "fatal" or "risk"
    fix: str = "setup"  # "redesign" | "patch" | "setup" -- how a failure can be lifted


# Upstream requirements, transcribed from the OneOS tree.
GATES: tuple[Gate, ...] = (
    Gate(
        "host_sdk",
        "Host Android SDK",
        "host ro.build.version.sdk must equal the guest image SDK (36 or 37)",
        "app-android/app/src/full/assets/root/oneos_root.sh:140,1912-1913",
        "fatal",
        "redesign",
    ),
    Gate(
        "app_minsdk",
        "OneOS app install floor",
        "minSdk 31 (Android 12)",
        "app-android/app/build.gradle.kts:514",
        "fatal",
        "patch",
    ),
    Gate(
        "host_bits",
        "Host userspace bitness",
        "64-bit userspace with /system/lib64; no 32-bit guest zygote is ever started",
        "docs/app/compat-safety-logs.md 1.7; switcher/assets/guest_props.sh:2327",
        "fatal",
        "redesign",
    ),
    Gate(
        "system_lib64",
        "Host /system/lib64 present",
        "guest_prepare.sh binds host lib64 libraries into the guest",
        "switcher/assets/guest_prepare.sh:746-780,1071",
        "fatal",
        "redesign",
    ),
    Gate(
        "app_process64",
        "Host app_process64 present",
        "zygote_exec execs app_process64",
        "switcher/native/zygote_launcher.c",
        "fatal",
        "redesign",
    ),
    Gate(
        "guest_arm64",
        "Guest image ABI",
        "guest must carry arm64-v8a",
        "docs/app/compat-safety-logs.md 1.7",
        "fatal",
        "redesign",
    ),
    Gate(
        "guest_image",
        "Guest image available for this SDK",
        "a staged ext4 image family exists for the host SDK",
        "docs/app/compat-safety-logs.md 1.6; oneos_root.sh:140",
        "fatal",
        "redesign",
    ),
    Gate(
        "installd_abi",
        "installd ABI",
        "host IInstalld table must be derivable and match the patcher's ALLOWED set (built for 36/37)",
        "docs/app/compat-safety-logs.md 1.5",
        "fatal",
        "patch",
    ),
    Gate(
        "free_data",
        "Free space on /data",
        ">= 11811160064 bytes (11 GiB)",
        "app-android/app/src/full/assets/root/oneos_root.sh:1953",
        "risk",
    ),
    Gate(
        "ram",
        "Memory",
        "guest system_server + zygote + apps; upstream strips preload below 8 GB",
        "switcher/assets/guest_prepare.sh:5127-5154",
        "risk",
    ),
    Gate(
        "root",
        "Root manager",
        "KernelSU/Magisk/APatch with busybox and resetprop",
        "docs/app/compat-safety-logs.md 1.4; oneos_root.sh:1962-1966",
        "risk",
    ),
    Gate(
        "cpu_features",
        "CPU features",
        "ColorOS images need SVE2 and SME",
        "app-android/core/model/src/main/kotlin/com/fahadali/oneos/core/model/Cpu.kt:155",
        "risk",
    ),
    Gate(
        "kernel_features",
        "Kernel features",
        "pivot_root, mount namespaces, loop ext4, permissive SELinux (binderfs optional)",
        "switcher/assets/guest_start.sh:14; guest_prepare.sh:430-432",
        "fatal",
        "setup",
    ),
)

MIN_FREE_DATA = 11811160064
SUPPORTED_HOST_SDKS = (36, 37)
APP_MIN_SDK = 31


def _fact(profile: dict, name: str):
    entry = profile.get("facts", {}).get(name)
    if entry is None:
        return None
    return entry.get("value")


def evaluate(profile: dict) -> list[dict]:
    """Return one result row per gate: {gate, value, verdict, reason}."""
    caps = profile.get("capabilities", {})
    rows: list[dict] = []

    def add(gate_id: str, value, verdict: str, reason: str) -> None:
        rows.append({"gate": gate_id, "value": value, "verdict": verdict, "reason": reason})

    sdk = _fact(profile, "sdk")
    if sdk in SUPPORTED_HOST_SDKS:
        add("host_sdk", sdk, OK, "host SDK matches an upstream image family")
    else:
        add(
            "host_sdk",
            sdk,
            BLOCK,
            f"upstream stages only SDK {SUPPORTED_HOST_SDKS[0]}/{SUPPORTED_HOST_SDKS[1]} images; host is {sdk}",
        )

    if isinstance(sdk, int) and sdk >= APP_MIN_SDK:
        add("app_minsdk", sdk, OK, "APK installs")
    else:
        add("app_minsdk", sdk, BLOCK, f"minSdk {APP_MIN_SDK} > host API {sdk}: the APK cannot install")

    bits = _fact(profile, "userspaceBits")
    if bits == 64:
        add("host_bits", bits, OK, "64-bit userspace")
    else:
        add("host_bits", bits, BLOCK, f"{bits}-bit userspace; OneOS never starts a 32-bit guest zygote")

    has_lib64 = _fact(profile, "hasSystemLib64")
    add(
        "system_lib64",
        has_lib64,
        OK if has_lib64 else BLOCK,
        "/system/lib64 present" if has_lib64 else "no /system/lib64: the guest staging cannot bind host libraries",
    )

    has_ap64 = _fact(profile, "hasAppProcess64")
    add(
        "app_process64",
        has_ap64,
        OK if has_ap64 else BLOCK,
        "app_process64 present" if has_ap64 else "zygote_exec has nothing to exec",
    )

    abi64 = _fact(profile, "abilist64") or ""
    has_arm64 = "arm64" in abi64
    add(
        "guest_arm64",
        abi64 or "(empty)",
        OK if has_arm64 else BLOCK,
        "host reports arm64-v8a" if has_arm64 else "host has no arm64 ABI, and no arm64 guest can run on a 32-bit userspace",
    )

    images = profile.get("guestImages") or []
    add(
        "guest_image",
        len(images),
        OK if images else BLOCK,
        f"{len(images)} image(s) staged for API {sdk}" if images else f"no guest image family exists for API {sdk}",
    )

    # The installd remapper is generated for the 36/37 transaction set.
    add(
        "installd_abi",
        sdk,
        OK if sdk in SUPPORTED_HOST_SDKS else BLOCK,
        "table derivable for this SDK" if sdk in SUPPORTED_HOST_SDKS else f"API {sdk} IInstalld differs; no ALLOWED set exists",
    )

    free = _fact(profile, "freeDataBytes")
    if free is None:
        add("free_data", None, UNKNOWN, "not measured: run the probe")
    elif free >= MIN_FREE_DATA:
        add("free_data", free, OK, "enough room for the image and its data")
    else:
        add("free_data", free, BLOCK, f"{free} < {MIN_FREE_DATA} bytes")

    # Prefer the measured total over the nominal figure on the spec sheet.
    total = _fact(profile, "totalMemBytes")
    if total:
        gib = total / (1024 ** 3)
        if total >= 8 * 1024 ** 3:
            add("ram", f"{gib:.2f} GB", OK, "at or above the size upstream tunes for")
        else:
            add("ram", f"{gib:.2f} GB", WARN,
                f"{gib:.2f} GB measured is below the 8 GB the upstream preload tuning assumes")
        ram = None
    else:
        ram = profile.get("ramGb")
        if ram is None:
            add("ram", None, UNKNOWN, "not stated")
        elif ram >= 8:
            add("ram", ram, OK, "at or above the size upstream tunes for")
        else:
            add("ram", ram, WARN, f"{ram} GB is below the 8 GB the upstream preload tuning assumes")

    rooted = _fact(profile, "rooted")
    manager = _fact(profile, "rootManager")
    if rooted and manager:
        add("root", manager, OK, "root manager present")
    else:
        add("root", manager or "none", BLOCK, "no root manager: every switching path refuses")

    feats = set(_fact(profile, "cpuFeatures") or [])
    if {"sve2", "sme"} <= feats:
        add("cpu_features", ",".join(sorted(feats)) or "-", OK, "SVE2 and SME present")
    else:
        add(
            "cpu_features",
            ",".join(sorted(feats)) or "none",
            WARN,
            "ColorOS images need SVE2+SME; other image families do not",
        )

    needed = {"pivotRoot": "pivot_root", "mountNamespaces": "mount namespaces", "loopExt4": "loop ext4",
              "selinuxPermissiveToggle": "setenforce"}
    missing = [label for key, label in needed.items() if not caps.get(key)]
    if missing:
        add("kernel_features", ",".join(missing), BLOCK, "missing: " + ", ".join(missing))
    else:
        add("kernel_features", "ok", OK, "all required kernel features present")

    return rows


GATE_FIX = {g.id: g.fix for g in GATES}


def summary(rows: list[dict]) -> dict:
    counts = {BLOCK: 0, WARN: 0, OK: 0, UNKNOWN: 0}
    for row in rows:
        counts[row["verdict"]] = counts.get(row["verdict"], 0) + 1
    blocked = [r["gate"] for r in rows if r["verdict"] == BLOCK]
    structural = [g for g in blocked if GATE_FIX.get(g) == "redesign"]
    patchable = [g for g in blocked if GATE_FIX.get(g) == "patch"]
    setup = [g for g in blocked if GATE_FIX.get(g) == "setup"]
    if structural:
        verdict = "NOT PORTABLE"
    elif patchable:
        verdict = "NEEDS A FORK"
    elif setup:
        verdict = "SETUP ONLY"
    elif counts[WARN] or counts[UNKNOWN]:
        verdict = "CONDITIONAL"
    else:
        verdict = "PORTABLE"
    return {
        "counts": counts,
        "verdict": verdict,
        "blockers": blocked,
        "structural": structural,
        "patchable": patchable,
        "setup": setup,
    }


def render(profile: dict, rows: list[dict]) -> str:
    width = max(len(r["gate"]) for r in rows)
    out = [f"device: {profile.get('model')} ({profile.get('codename')})", ""]
    out.append(f"{'gate'.ljust(width)}  state      value")
    out.append(f"{'-' * width}  ---------  -----")
    for row in rows:
        state = STATE.get(row["verdict"], row["verdict"])
        out.append(f"{row['gate'].ljust(width)}  {state:<9}  {row['value']}")
    s = summary(rows)
    out.append("")
    out.append(
        "counts: {OK} verified, {WARN} caution, {BLOCK} blocked, {UNKNOWN} unknown".format(
            **s["counts"])
    )
    out.append(f"verdict: {s['verdict']}")
    if s["structural"]:
        out.append("needs a redesign (no configuration lifts these): " + ", ".join(s["structural"]))
    if s["patchable"]:
        out.append("needs a fork or patch: " + ", ".join(s["patchable"]))
    if s["setup"]:
        out.append("needs device setup: " + ", ".join(s["setup"]))
    out.append("")
    out.append("details:")
    for row in rows:
        out.append(f"  {row['gate']}: {row['reason']}")
    return "\n".join(out)


def main(argv: list[str]) -> int:
    path = Path(argv[1]) if len(argv) > 1 else Path(__file__).resolve().parents[1] / "devices/samsung/j8/device.json"
    try:
        profile = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        print(f"cannot read profile {path}: {exc}", file=sys.stderr)
        return 3
    rows = evaluate(profile)
    print(render(profile, rows))
    return 2 if summary(rows)["verdict"] in ("NOT PORTABLE", "NEEDS A FORK") else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
