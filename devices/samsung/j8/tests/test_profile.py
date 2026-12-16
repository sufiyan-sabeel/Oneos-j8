#!/usr/bin/env python3
"""Host-side tests for the Galaxy J8 device profile.

Run with:  python3 devices/samsung/j8/tests/test_profile.py
       or: python3 -m unittest discover -s devices/samsung/j8/tests -p 'test_*.py'

No phone, no Android SDK, no third-party packages.
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]  # .../j8-port
DEVICE = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))

import j8_gates  # noqa: E402


def load_profile() -> dict:
    return json.loads((DEVICE / "device.json").read_text())


def supported_phone_profile() -> dict:
    """A phone the evaluator must accept, so the tests prove it is not rigged."""
    return {
        "id": "test-sultra",
        "model": "SM-S948B",
        "codename": "m3q",
        "ramGb": 12,
        "guestImages": [{"image": "coloros17-findx9u"}],
        "facts": {
            "sdk": {"value": 37},
            "userspaceBits": {"value": 64},
            "hasSystemLib64": {"value": True},
            "hasAppProcess64": {"value": True},
            "abilist64": {"value": "arm64-v8a"},
            "freeDataBytes": {"value": 400 * 1024**3},
            "rooted": {"value": True},
            "rootManager": {"value": "KernelSU"},
            "cpuFeatures": {"value": ["sve2", "sme"]},
        },
        "capabilities": {
            "pivotRoot": True,
            "mountNamespaces": True,
            "loopExt4": True,
            "binderfs": True,
            "selinuxPermissiveToggle": True,
        },
    }


class ProfileTests(unittest.TestCase):
    def setUp(self) -> None:
        self.profile = load_profile()

    def test_identity_matches_the_brief(self) -> None:
        self.assertEqual(self.profile["model"], "SM-J810G")
        self.assertEqual(self.profile["codename"], "j8y18lte")

    def test_every_fact_has_provenance(self) -> None:
        for name, entry in self.profile["facts"].items():
            with self.subTest(fact=name):
                self.assertIn(entry.get("confidence"), {"verified", "measured", "assumed", "unknown"})
                self.assertTrue(entry.get("source"), f"{name} has no source")

    def test_verified_facts_are_not_contradicted(self) -> None:
        facts = self.profile["facts"]
        self.assertEqual(facts["sdk"]["value"], 29)
        self.assertEqual(facts["userspaceBits"]["value"], 32)
        self.assertFalse(facts["hasSystemLib64"]["value"])
        self.assertEqual(facts["trebleAbiClass"]["value"], "arm_binder64")

    def test_the_profile_records_how_it_was_measured(self) -> None:
        self.assertEqual(self.profile["measuredAt"], "2026-12-16")
        self.assertIn("0.2.0", self.profile["measuredWith"])
        # Every measured fact names where the number came from.
        for name, entry in self.profile["facts"].items():
            if entry["confidence"] == "measured":
                self.assertTrue(entry["source"], name)

    def test_no_guest_image_is_claimed(self) -> None:
        # If someone adds an image here without one existing, the evaluator
        # would start reporting progress that has not happened.
        self.assertEqual(self.profile["guestImages"], [])

    def test_status_is_blocked_with_a_reason(self) -> None:
        self.assertEqual(self.profile["status"], "blocked")
        self.assertTrue(self.profile["statusReason"])


class GateTests(unittest.TestCase):
    def test_every_gate_is_evaluated(self) -> None:
        rows = j8_gates.evaluate(load_profile())
        self.assertEqual({r["gate"] for r in rows}, {g.id for g in j8_gates.GATES})
        self.assertEqual(len(rows), len(j8_gates.GATES))

    def test_j8_verdict_is_not_portable(self) -> None:
        rows = j8_gates.evaluate(load_profile())
        s = j8_gates.summary(rows)
        self.assertEqual(s["verdict"], "NOT PORTABLE")

    def test_structural_blockers_are_the_bitness_and_sdk_gates(self) -> None:
        rows = j8_gates.evaluate(load_profile())
        structural = set(j8_gates.summary(rows)["structural"])
        for gate in ("host_sdk", "host_bits", "system_lib64", "app_process64", "guest_arm64", "guest_image"):
            self.assertIn(gate, structural)

    def test_kernel_features_are_not_the_problem(self) -> None:
        # An honest audit must not blame the kernel when it is fine.
        rows = {r["gate"]: r for r in j8_gates.evaluate(load_profile())}
        self.assertEqual(rows["kernel_features"]["verdict"], j8_gates.OK)

    def test_supported_phone_passes(self) -> None:
        rows = j8_gates.evaluate(supported_phone_profile())
        s = j8_gates.summary(rows)
        self.assertEqual(s["verdict"], "PORTABLE", s)

    def test_each_gate_names_its_upstream_source(self) -> None:
        for gate in j8_gates.GATES:
            with self.subTest(gate=gate.id):
                self.assertRegex(gate.source, r"\.(sh|kt|kts|c|md)(:|$| )")
                self.assertIn(gate.fix, {"redesign", "patch", "setup"})

    def test_unmeasured_free_space_is_unknown_not_ok(self) -> None:
        # The device has now been measured, so build a profile with the fact
        # removed: an unmeasured value must never read as a pass.
        profile = load_profile()
        del profile["facts"]["freeDataBytes"]
        rows = {r["gate"]: r for r in j8_gates.evaluate(profile)}
        self.assertEqual(rows["free_data"]["verdict"], j8_gates.UNKNOWN)

    def test_measured_free_space_blocks_the_device(self) -> None:
        # 2.09 GB free was reported by the diagnostic app on the real phone.
        rows = {r["gate"]: r for r in j8_gates.evaluate(load_profile())}
        self.assertEqual(rows["free_data"]["verdict"], j8_gates.BLOCK)
        self.assertEqual(rows["free_data"]["value"], 2244022784)

    def test_ram_uses_the_measured_total(self) -> None:
        rows = {r["gate"]: r for r in j8_gates.evaluate(load_profile())}
        self.assertEqual(rows["ram"]["verdict"], j8_gates.WARN)
        self.assertIn("3.46", rows["ram"]["value"])

    def test_no_gate_is_unknown_on_the_measured_profile(self) -> None:
        rows = j8_gates.evaluate(load_profile())
        unknown = [r["gate"] for r in rows if r["verdict"] == j8_gates.UNKNOWN]
        self.assertEqual(unknown, [], f"still unmeasured: {unknown}")


class ProbeTests(unittest.TestCase):
    def setUp(self) -> None:
        self.script = DEVICE / "probes" / "j8_probe.sh"

    def test_syntax(self) -> None:
        r = subprocess.run(["sh", "-n", str(self.script)], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_refuses_a_non_android_host(self) -> None:
        r = subprocess.run(
            ["/bin/sh", str(self.script)],
            capture_output=True,
            text=True,
            env={"PATH": "/nonexistent", "HOME": "/tmp"},
        )
        self.assertEqual(r.returncode, 4)
        self.assertIn("not an Android host", r.stdout)

    def test_runs_against_a_simulated_android_10_host(self) -> None:
        props = {
            "ro.product.model": "SM-J810G",
            "ro.product.device": "j8y18lte",
            "ro.build.version.sdk": "29",
            "ro.build.version.release": "10",
            "ro.build.version.oneui": "20000",
            "ro.product.cpu.abilist": "armeabi-v7a,armeabi",
            "ro.product.cpu.abilist64": "",
            "ro.product.cpu.abilist32": "armeabi-v7a,armeabi",
            "ro.board.platform": "msm8953",
            "ro.treble.enabled": "true",
            "ro.vndk.version": "29",
        }
        with tempfile.TemporaryDirectory() as tmp:
            bindir = Path(tmp)
            getprop = bindir / "getprop"
            lines = ["#!/bin/sh", 'case "$1" in']
            for k, v in props.items():
                lines.append(f'  {k}) echo "{v}" ;;')
            lines += ['  *) echo "" ;;', "esac"]
            getprop.write_text("\n".join(lines) + "\n")
            getprop.chmod(0o755)
            env = {"PATH": f"{bindir}:/usr/bin:/bin", "HOME": tmp}
            r = subprocess.run(["sh", str(self.script)], capture_output=True, text=True, env=env)

        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("32-bit-only userspace", r.stdout)
        self.assertIn("host SDK is 36 or 37", r.stdout)
        self.assertIn("BLOCK 29", r.stdout)
        self.assertRegex(r.stdout, r"RESULT: [1-9]\d* blocking gate")

    def test_probe_never_writes(self) -> None:
        # Scan only executable lines: comments describe the probe, they do not run.
        text = "\n".join(
            line for line in self.script.read_text().splitlines()
            if not line.lstrip().startswith("#")
        )
        banned = [
            r"\brm\s", r"\bmv\s", r"\bcp\s", r"\bmkdir\b", r"\bmount\b", r"\bsetprop\b",
            r"\bchmod\b", r"\bdd\s", r"\breboot\b", r"\bpm\s+(install|uninstall|clear)\b",
            r">\s*/(?!dev/null|sdcard/|data/local/tmp/)", r"\bkill\b", r"\bam\s+(start|force-stop)\b",
        ]
        for pattern in banned:
            with self.subTest(pattern=pattern):
                self.assertIsNone(re.search(pattern, text), f"probe contains {pattern}")


class CommandListTests(unittest.TestCase):
    """The commands.list file must stay in the upstream probe grammar."""

    ENTRY = re.compile(r"^(run|files)\s+(\S+)\s+(\d+)\s+(\S+)\s+'(.*)'\s*$", re.S)

    def setUp(self) -> None:
        self.text = (DEVICE / "probes" / "commands.list").read_text()

    def _entries(self) -> list[tuple[str, str, int, str, str]]:
        # Entries may span lines; split on lines starting with run/files, and end
        # a block at the next comment line so trailing #: notes stay out of it.
        blocks, current = [], []
        for line in self.text.splitlines():
            if line.startswith(("run ", "files ")):
                if current:
                    blocks.append("\n".join(current))
                current = [line]
            elif line.startswith("#"):
                if current:
                    blocks.append("\n".join(current))
                current = []
            elif current:
                current.append(line)
        if current:
            blocks.append("\n".join(current))
        out = []
        for block in blocks:
            m = self.ENTRY.match(block.strip())
            self.assertIsNotNone(m, f"entry does not match the grammar:\n{block}")
            out.append((m.group(1), m.group(2), int(m.group(3)), m.group(4), m.group(5)))
        return out

    def test_entries_parse(self) -> None:
        entries = self._entries()
        self.assertGreaterEqual(len(entries), 12)

    def test_ids_are_unique(self) -> None:
        ids = [e[1] for e in self._entries()]
        self.assertEqual(len(ids), len(set(ids)))

    def test_timeouts_are_sane(self) -> None:
        for kind, ident, timeout, _out, _cmd in self._entries():
            with self.subTest(entry=ident):
                self.assertGreater(timeout, 0)
                self.assertLessEqual(timeout, 60)

    def test_commands_use_double_quotes_only(self) -> None:
        # The upstream runner wraps the command in single quotes.
        for _kind, ident, _t, _o, cmd in self._entries():
            with self.subTest(entry=ident):
                self.assertNotIn("'", cmd)

    def test_commands_are_read_only(self) -> None:
        banned = [r"\brm\b", r"\bmv\b", r"\bmount\b", r"\bsetprop\b", r"\bdd\b",
                  r"\bmkdir\b", r"\breboot\b", r"\bpm (install|uninstall|clear)\b",
                  r"\bsetenforce\b", r"\bkill\b"]
        for _kind, ident, _t, _o, cmd in self._entries():
            for pattern in banned:
                with self.subTest(entry=ident, pattern=pattern):
                    self.assertIsNone(re.search(pattern, cmd), f"{ident} contains {pattern}")


if __name__ == "__main__":
    unittest.main(verbosity=2)
