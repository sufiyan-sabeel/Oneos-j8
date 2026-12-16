#!/usr/bin/env python3
"""Fail if the app's gate ids drift from the device profile's gate table, or if
any gate is missing the plain-English explanation the UI and the reports show.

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

MIN_EXPLANATION = 120  # characters; below this it is a label, not an explanation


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


def gate_calls() -> list[list[str]]:
    """Split every `new Gate(...)` call into its top-level arguments.

    A small scanner rather than a regex: the arguments contain commas and
    parentheses inside string literals and ternaries.
    """
    text = JAVA.read_text()
    calls: list[list[str]] = []
    i = 0
    while True:
        start = text.find("new Gate(", i)
        if start < 0:
            break
        j = start + len("new Gate(")
        depth = 1
        in_str = False
        esc = False
        args: list[str] = []
        current: list[str] = []
        while j < len(text) and depth > 0:
            c = text[j]
            if in_str:
                current.append(c)
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == '"':
                    in_str = False
            else:
                if c == '"':
                    in_str = True
                    current.append(c)
                elif c in "([{":
                    depth += 1
                    current.append(c)
                elif c in ")]}":
                    depth -= 1
                    if depth == 0:
                        break
                    current.append(c)
                elif c == "," and depth == 1:
                    args.append("".join(current).strip())
                    current = []
                else:
                    current.append(c)
            j += 1
        tail = "".join(current).strip()
        if tail:
            args.append(tail)
        calls.append(args)
        i = j
    return calls


def explanation_of(args: list[str]) -> str | None:
    """The last argument as text.

    Usually a string literal (possibly concatenated). A gate helper may pass a
    local variable instead, in which case the variable's own assignment is
    resolved and its literals joined.
    """
    if not args:
        return None
    last = args[-1].strip()

    if last.startswith('"'):
        parts = re.findall(r'"((?:[^"\\]|\\.)*)"', last)
        return "".join(parts) if parts else None

    ident = last
    if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", ident):
        return None

    text = JAVA.read_text()
    m = re.search(r"String\s+" + re.escape(ident) + r"\s*=\s*(.+?);", text, re.S)
    if not m:
        return None
    parts = re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1))
    return "".join(parts) if parts else None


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

    # Every constructed gate must explain itself.
    explained: dict[str, int] = {}
    for args in gate_calls():
        if not args or not args[0].startswith('"'):
            problems.append("a `new Gate(...)` call does not start with a string id")
            continue
        gid = args[0].strip('"')
        text = explanation_of(args)
        if text is None:
            problems.append(f"{gid}: the last argument is not an explanation string")
            continue
        if len(text) < MIN_EXPLANATION:
            problems.append(f"{gid}: explanation is only {len(text)} chars "
                            f"(minimum {MIN_EXPLANATION})")
        explained[gid] = max(explained.get(gid, 0), len(text))

    not_explained = [g for g in java if g not in explained]
    if not_explained:
        problems.append(f"no explanation found for: {', '.join(not_explained)}")

    print(f"app gates     ({len(java)}): {', '.join(java)}")
    print(f"profile gates ({len(profile)}): {', '.join(profile)}")
    if extra:
        print("declared extras:")
        for g in extra:
            print(f"  {g}: {EXTRAS.get(g, 'UNDECLARED')}")
    if explained:
        lengths = sorted(explained.items(), key=lambda kv: kv[1])
        print(f"explanations  ({len(explained)}): shortest {lengths[0][0]} "
              f"at {lengths[0][1]} chars, longest {lengths[-1][0]} at {lengths[-1][1]}")

    if problems:
        print("\nFAIL", file=sys.stderr)
        for p in problems:
            print(f"  - {p}", file=sys.stderr)
        return 1

    print("\nOK: app and profile agree on every gate, and every gate is explained")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
