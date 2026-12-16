"""Tests for the app's sources and for the workflows that build it.

These run with no Android toolchain and no device: they check the invariants a
reader can check by reading the files, which is where most of this project's
regressions would come from.

Run:  python3 -m unittest discover -s tests -v
"""

from __future__ import annotations

import json
import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA_DIR = ROOT / "app/src/main/java/com/oneos/j8/diagnostic"
WORKFLOWS = ROOT / ".github/workflows"

sys.path.insert(0, str(ROOT / "tools"))


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class GateExplanationTests(unittest.TestCase):
    """Requirement: every one of the 14 gates explains itself."""

    def setUp(self) -> None:
        self.engine = read(JAVA_DIR / "GateEngine.java")

    def test_fourteen_gates(self) -> None:
        ids = []
        for gid in re.findall(r'new\s+Gate\(\s*"([a-z0-9_]+)"', self.engine):
            if gid not in ids:
                ids.append(gid)
        self.assertEqual(len(ids), 14, ids)

    def test_every_gate_has_a_long_explanation(self) -> None:
        # The explanation is the last constructor argument. Rather than re-parse
        # Java here, run the checker that does, and require it to pass.
        import subprocess
        r = subprocess.run([sys.executable, str(ROOT / "scripts/check_gate_parity.py")],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("every gate is explained", r.stdout)

    def test_gate_constructor_requires_an_explanation(self) -> None:
        gate = read(JAVA_DIR / "Gate.java")
        self.assertIn("public final String explanation;", gate)
        self.assertIn("String explanation)", gate)
        # A six-argument constructor would silently drop the explanation.
        self.assertNotRegex(gate, r"public Gate\([^)]*String detail\)\s*\{")


class StateTests(unittest.TestCase):
    """Requirement: a clear distinction between verified, blocked and unknown."""

    def setUp(self) -> None:
        self.gate = read(JAVA_DIR / "Gate.java")

    def test_four_states_exist(self) -> None:
        for label in ("VERIFIED", "CAUTION", "BLOCKED", "UNKNOWN"):
            self.assertIn('"' + label + '"', self.gate)

    def test_no_enum(self) -> None:
        # d8 in build-tools 34 fails with an internal error on an enum when
        # several classes are compiled together; the states are static
        # instances. Comments are stripped first, because the file explains
        # that history in prose.
        code = re.sub(r"/\*.*?\*/", "", self.gate, flags=re.S)
        code = re.sub(r"//[^\n]*", "", code)
        self.assertNotRegex(code, r"\benum\s+[A-Z]")

    def test_states_are_documented(self) -> None:
        self.assertIn("measured on this device", self.gate)
        self.assertIn("could not be measured", self.gate)


class ReportTests(unittest.TestCase):
    """Requirement: exportable HTML and TXT, with nothing unescaped."""

    def setUp(self) -> None:
        self.rw = read(JAVA_DIR / "ReportWriter.java")

    def test_both_formats_exist(self) -> None:
        self.assertIn("buildTxt", self.rw)
        self.assertIn("buildHtml", self.rw)

    def test_html_escaper_handles_all_five(self) -> None:
        for pair in (("&", "&amp;"), ("<", "&lt;"), (">", "&gt;"),
                     ('"', "&quot;"), ("'", "&#39;")):
            self.assertIn(pair[1], self.rw, pair[1])

    def test_every_device_string_is_escaped(self) -> None:
        # Device values reach the HTML only through esc() or kv(), both of which
        # escape. A bare `.append(f.something)` would bypass that.
        html = self.rw[self.rw.index("public static String buildHtml"):self.rw.index("// ----------------------------------------------------------------- files")]
        for fact in ("f.model", "f.fingerprint", "f.device", "f.oneUi",
                     "g.explanation", "g.requirement", "g.value", "s.summary", "s.note"):
            self.assertNotIn(".append(" + fact + ")", html,
                             f"{fact} is appended without escaping")
        # And the escaping helpers are actually used.
        self.assertGreaterEqual(html.count("esc("), 20)
        self.assertGreaterEqual(html.count("kv(h,"), 10)

    def test_disclaimer_is_in_both_formats(self) -> None:
        self.assertIn("DISCLAIMER", self.rw)
        self.assertGreaterEqual(self.rw.count("DISCLAIMER"), 2)

    def test_never_claims_to_run_oneos(self) -> None:
        text = self.rw + read(JAVA_DIR / "MainActivity.java")
        self.assertIn("does not run, boot", text)
        for claim in ("guest boots successfully", "OneOS is running", "runs OneOS"):
            self.assertNotIn(claim, text)


class ArchAndKernelTests(unittest.TestCase):
    """Requirements: detailed ARM detection, binder and kernel diagnostics."""

    def setUp(self) -> None:
        self.diag = read(JAVA_DIR / "Diagnostics.java")
        self.facts = read(JAVA_DIR / "DeviceFacts.java")

    def test_arm_section_covers_both_bitnesses(self) -> None:
        for needle in ("abilist64", "abilist32", "/system/lib64", "app_process64",
                       "app_process32", "dex2oat64", "ELF"):
            self.assertIn(needle, self.diag, needle)

    def test_elf_reader_exists_and_checks_the_magic(self) -> None:
        self.assertIn("elfClass", self.facts)
        self.assertIn("0x7f", self.facts)
        self.assertIn("EM_AARCH64", self.facts)
        self.assertIn("EM_ARM", self.facts)

    def test_cpu_part_decoding(self) -> None:
        self.assertIn("Cortex-A53", self.diag)
        self.assertIn("partNames", self.diag)

    def test_binder_section_explains_the_single_context(self) -> None:
        self.assertIn("binder-control", self.diag)
        self.assertIn("handle 0", self.diag)
        self.assertIn("Linux 5.0", self.diag)

    def test_kernel_section_checks_binderfs_threshold(self) -> None:
        self.assertIn("binderfs", self.diag)
        self.assertIn("5, 0", self.diag)
        for needle in ("mount namespaces", "pivot_root", "loop device", "cgroup v2"):
            self.assertIn(needle, self.diag, needle)

    def test_parse_kernel(self) -> None:
        src = self.facts
        self.assertIn("static int[] parseKernel", src)
        # The J8's own version string is the example the parser must survive.
        self.assertIn("3.18.124", read(ROOT / "devices/samsung/j8/device.json"))


class UiTests(unittest.TestCase):
    def setUp(self) -> None:
        self.main = read(JAVA_DIR / "MainActivity.java")
        self.info = read(JAVA_DIR / "DeviceInfoActivity.java")
        self.manifest = read(ROOT / "app/src/main/AndroidManifest.xml")

    def test_device_info_screen_exists_and_is_registered(self) -> None:
        self.assertIn("DeviceInfoActivity", self.manifest)
        self.assertIn("android:exported=\"false\"", self.manifest)
        self.assertIn("startActivity", self.main)

    def test_dashboard_offers_both_exports(self) -> None:
        self.assertIn('export("txt"', self.main)
        self.assertIn('export("html"', self.main)

    def test_no_anonymous_inner_classes(self) -> None:
        # d8 in build-tools 34 fails on them; the code uses lambdas instead.
        for path in JAVA_DIR.glob("*.java"):
            self.assertNotIn("new View.OnClickListener()", read(path), path.name)

    def test_no_permissions_declared(self) -> None:
        self.assertNotIn("<uses-permission", self.manifest)

    def test_version_is_0_3_0(self) -> None:
        gradle = read(ROOT / "app/build.gradle.kts")
        self.assertIn('versionName = "0.3.0"', gradle)
        self.assertIn("versionCode = 3", gradle)
        self.assertIn("minSdk = 29", gradle)

    def test_guest_manager_screen_registered(self) -> None:
        self.assertIn("GuestManagerActivity", self.manifest)


class NativeProbeTests(unittest.TestCase):
    """The native capability probe: real syscalls, and nothing destructive."""

    def setUp(self) -> None:
        self.c = read(ROOT / "app/src/main/cpp/j8probe.c")
        self.java = read(JAVA_DIR / "NativeProbe.java")

    def test_every_native_method_has_a_jni_symbol(self) -> None:
        declared = re.findall(r"private static native String (\w+)\(", self.java)
        self.assertGreaterEqual(len(declared), 8, declared)
        for name in declared:
            symbol = f"Java_com_oneos_j8_diagnostic_NativeProbe_{name}"
            self.assertIn(symbol, self.c, f"missing JNI symbol for {name}")

    def test_probes_the_syscalls_that_decide_feasibility(self) -> None:
        for call in ("unshare", "fork", "waitpid", "statvfs", "open"):
            self.assertIn(call, self.c, call)
        self.assertIn("CLONE_NEWNS", self.c)
        self.assertIn("CLONE_NEWUSER", self.c)
        self.assertIn("BINDER_VERSION", self.c)

    def test_unshare_runs_in_a_child_that_exits(self) -> None:
        # A namespace change must never touch the process that hosts the JVM.
        idx = self.c.index("static void try_unshare")
        body = self.c[idx:idx + 900]
        self.assertIn("fork()", body)
        self.assertIn("_exit(", body)

    def test_nothing_destructive(self) -> None:
        code = re.sub(r"/\*.*?\*/", "", self.c, flags=re.S)
        code = re.sub(r"//[^\n]*", "", code)
        for banned in ("mount(", "umount(", "unlink(", "rename(", "system(", "execv(",
                       "chmod(", "chown(", "mkdir(", "rmdir(", "write("):
            self.assertNotIn(banned, code, f"j8probe.c calls {banned}")
        # The only exec allowed is the device's own /system/bin/true.
        self.assertIn('execl("/system/bin/true"', self.c)

    def test_no_ioctl_that_changes_state(self) -> None:
        # Only BINDER_VERSION, which is a query.
        self.assertEqual(len(re.findall(r"\bioctl\(", self.c)), 1)
        self.assertIn("BINDER_VERSION", self.c)

    def test_returns_code_prefixed_strings(self) -> None:
        for code in ('"OK"', '"E"', '"NA|'):
            self.assertIn(code, self.c, f"j8probe.c never emits {code}")
        # The Java side understands the same vocabulary.
        self.assertIn('startsWith("OK|")', self.java)
        self.assertIn('return "NA|', self.java)

    def test_library_load_failure_never_throws(self) -> None:
        self.assertIn("catch (Throwable t)", self.java)
        self.assertIn("native library not loaded", self.java)

    def test_cmake_builds_with_warnings_as_errors(self) -> None:
        cmake = read(ROOT / "app/src/main/cpp/CMakeLists.txt")
        self.assertIn("-Werror", cmake)
        self.assertIn("add_library(j8probe SHARED", cmake)

    def test_both_abis_are_configured(self) -> None:
        gradle = read(ROOT / "app/build.gradle.kts")
        self.assertIn('"armeabi-v7a"', gradle)
        self.assertIn('"arm64-v8a"', gradle)
        self.assertIn("externalNativeBuild", gradle)
        self.assertIn('ndkVersion = "26.1.10909125"', gradle)


class GuestManagerTests(unittest.TestCase):
    """The manager must measure and refuse, never simulate a boot."""

    def setUp(self) -> None:
        self.gm = read(JAVA_DIR / "GuestManager.java")
        self.ui = read(JAVA_DIR / "GuestManagerActivity.java")

    def test_pipeline_has_the_expected_steps(self) -> None:
        for step in ("Guest system image", "Storage for the image", "Available memory",
                     "Mount namespace", "User namespace", "Binder context", "Root",
                     "Guest architecture"):
            self.assertIn(step, self.gm, step)

    def test_uses_the_native_probe_rather_than_guessing(self) -> None:
        self.assertIn("NativeProbe.mountNamespace()", self.gm)
        self.assertIn("NativeProbe.userNamespace()", self.gm)
        self.assertIn("NativeProbe.binder(", self.gm)

    def test_thresholds_are_stated(self) -> None:
        self.assertIn("MIN_GUEST_STORAGE", self.gm)
        self.assertIn("MIN_GUEST_RAM", self.gm)

    def test_no_fake_boot(self) -> None:
        # Claims a real runtime would make; none of them may appear.
        joined = self.gm + self.ui
        for claim in ("Boot complete", "guest started", "Starting Android",
                      "guest is running", "Boot succeeded"):
            self.assertNotIn(claim, joined, f"manager claims: {claim}")
        # And the denial must be explicit rather than merely absent.
        flat = " ".join(self.ui.split())
        self.assertTrue("boot animation" in flat, "the denial of a boot animation is missing")
        self.assertTrue("invents progress" in flat, "the denial of fake progress is missing")

    def test_says_plainly_that_nothing_boots(self) -> None:
        self.assertIn("Nothing here boots a guest system", self.ui)
        self.assertIn("no guest image", self.gm)

    def test_reports_the_first_blocker(self) -> None:
        self.assertIn("blocker()", self.gm)
        self.assertIn("blocked at", self.gm)

    def test_has_start_stop_and_log(self) -> None:
        for needle in ('"Start (run checks)"', '"Stop / clear"', "Diagnostic log",
                       "appendLog", "Export manager report"):
            self.assertIn(needle, self.ui, needle)


class WorkflowTests(unittest.TestCase):
    """Requirements: automated verification, secret-based signing, standalone
    emulator test."""

    @classmethod
    def setUpClass(cls) -> None:
        try:
            import yaml
        except ImportError:  # pragma: no cover
            raise unittest.SkipTest("PyYAML not installed")
        cls.yaml = yaml
        cls.build = yaml.safe_load(read(WORKFLOWS / "build.yml"))
        cls.emu = yaml.safe_load(read(WORKFLOWS / "emulator-api29.yml"))

    def test_build_triggers(self) -> None:
        # YAML parses the bare key `on` as True in YAML 1.1.
        triggers = self.build.get("on", self.build.get(True))
        self.assertIn("push", triggers)
        self.assertIn("pull_request", triggers)
        self.assertIn("workflow_dispatch", triggers)
        self.assertEqual(triggers["push"]["branches"], ["main"])
        self.assertEqual(triggers["push"]["tags"], ["v*"])

    def test_build_jobs(self) -> None:
        jobs = self.build["jobs"]
        for job in ("verify", "build", "release"):
            self.assertIn(job, jobs)
        self.assertEqual(jobs["build"]["needs"], "verify")
        self.assertEqual(jobs["release"]["needs"], "build")

    def test_jdk_21(self) -> None:
        text = read(WORKFLOWS / "build.yml")
        self.assertIn("java-version: '21'", text)

    def test_signing_uses_secrets_and_never_commits_a_key(self) -> None:
        text = read(WORKFLOWS / "build.yml")
        for secret in ("ONEOS_KEYSTORE_BASE64", "ONEOS_KEYSTORE_PASSWORD",
                       "ONEOS_KEY_ALIAS", "ONEOS_KEY_PASSWORD"):
            self.assertIn(secret, text, secret)
        # The keystore is written to the runner temp dir, never to the repo.
        self.assertIn('"${RUNNER_TEMP}/oneos-release.jks"', text)
        self.assertNotIn("keystore.properties", text)

    def test_manifest_and_signature_verification_is_automated(self) -> None:
        text = read(WORKFLOWS / "build.yml")
        self.assertIn("scripts/verify_apk.sh", text)
        self.assertIn("tools/apk_vs_j8.py", text)
        self.assertIn("signature verifies", text)
        self.assertIn("installs on Android 10", text)
        self.assertIn("sha256sum", text)

    def test_ndk_and_arm32_compilation(self) -> None:
        text = read(WORKFLOWS / "build.yml")
        self.assertIn("ndk;${NDK_VERSION}", text)
        self.assertIn("ANDROID_NDK_HOME", text)
        self.assertIn("libj8probe.so", text)
        self.assertIn("lib/armeabi-v7a/libj8probe.so", text)
        self.assertIn("armv7a-linux-androideabi29-clang", text)

    def test_release_only_on_tags(self) -> None:
        release = self.build["jobs"]["release"]
        self.assertIn("refs/tags/v", str(release.get("if", "")))

    def test_emulator_workflow_is_independent(self) -> None:
        triggers = self.emu.get("on", self.emu.get(True))
        self.assertIn("workflow_dispatch", triggers)
        self.assertNotIn("push", triggers, "the install test must not gate pushes")
        jobs = self.emu["jobs"]
        self.assertEqual(len(jobs), 1)
        job = list(jobs.values())[0]
        self.assertNotIn("needs", job)
        text = read(WORKFLOWS / "emulator-api29.yml")
        self.assertIn("api_level", text)
        self.assertIn("'29'", text)
        self.assertIn("adb install", text)
        self.assertIn("pidof", text)

    def test_no_privileged_or_flashing_steps(self) -> None:
        for path in WORKFLOWS.glob("*.yml"):
            text = read(path)
            for banned in ("fastboot", "odin", "heimdall", "flash ", "adb root",
                           "adb remount", "su -c"):
                self.assertNotIn(banned, text, f"{path.name} contains {banned}")


class ConfigTests(unittest.TestCase):
    def test_gate_config_is_valid_json_and_has_13_upstream_gates(self) -> None:
        data = json.loads(read(ROOT / "devices/samsung/j8/config/gates.json"))
        self.assertEqual(len(data["gates"]), 13)
        self.assertEqual(data["summary"]["verdict"], "NOT PORTABLE")

    def test_apk_basename_is_used_everywhere(self) -> None:
        text = read(WORKFLOWS / "build.yml")
        self.assertIn("OneOS-J8-Diagnostic", text)
        self.assertIn("APK_BASENAME", text)


if __name__ == "__main__":
    unittest.main(verbosity=2)
