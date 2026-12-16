#!/usr/bin/env python3
"""Fail if the app's gate ids drift from the device profile's gate table.

The app (app/src/main/java/com/oneos/j8/diagnostic/GateEngine.java) and the
command-line evaluator (tools/j8_gates.py) must agree on which gates exist.
The profile (devices/samsung/j8/config/gates.json) is the record of that table.
If they diverge, a report from the app and a report from CI can disagree about
the same phone, which is the one thing a diagnostic must never do.

Exit 0 when they agree, 1 when they do not.
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/oneos/j8/diagnostic/GateEngine.java"
GATES_JSON = ROOT / "devices/samsung/j8/config/gates.json"

# Gates the app evaluates that are not OneOS requirements. Each must say where
# it comes from, so an extra gate can never be an accident.
EXTRAS = {
    "binder_context": "docs/J8_RUNTIME_ARCHITECTURE.md section 1 (independent-runtime research)",
}


def java_gate_ids() -> list[str]:
    """Unique ids, in source order.

    A gate may be constructed more than once (a helper with an early UNKNOWN
    branch), so repeated construction is normal and is collapsed here.
    """
    text = JAVA.read_text()
    seen: list[str] = []
    for gid in re.findall(r'new\s+Gate\(\s*"([a-z0-9_]+)"', text):
        if gid not in seen:
            seen.append(gid)
    return seen


def profile_gate_ids() -> list[str]:
    data = json.loads(GATES_JSON.read_text())
    return [g["id"] for g in data["gates"]]


def main() -> int:
    if not JAVA.exists():
        print(f"missing {JAVA}", file=sys.stderr)
        return 1
    if not GATES_JSON.exists():
        print(f"missing {GATES_JSON}", file=sys.stderr)
        return 1

    java = java_gate_ids()
    profile = profile_gate_ids()

    problems: list[str] = []

    missing = [g for g in profile if g not in java]
    if missing:
        problems.append(f"the app does not evaluate: {', '.join(missing)}")

    extra = [g for g in java if g not in profile]
    undeclared = [g for g in extra if g not in EXTRAS]
    if undeclared:
        problems.append(f"the app evaluates gates not in the profile, and not declared: {', '.join(undeclared)}")

    print(f"app gates     ({len(java)}): {', '.join(java)}")
    print(f"profile gates ({len(profile)}): {', '.join(profile)}")
    if extra:
        print("declared extras:")
        for g in extra:
            print(f"  {g}: {EXTRAS.get(g, 'UNDECLARED')}")

    if problems:
        print("\nFAIL", file=sys.stderr)
        for p in problems:
            print(f"  - {p}", file=sys.stderr)
        return 1

    print("\nOK: app and profile agree on every gate")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
