"""以隔離的 Gradle 替身從正式驗收入口注入警告，不啟動 Android。"""
from contextlib import redirect_stdout
import io
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import build_docs
import check_security

TOOLS = Path(__file__).parent
REPORTS = [f"{module}/build/reports/lint-results-{variant}.xml"
           for module in ("net", "sample") for variant in ("debug", "release")]


class BuildChecksTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        (self.root / "tools").mkdir()
        self.runner = self.root / "tools/check_warnings.py"
        shutil.copyfile(TOOLS / "check_warnings.py", self.runner)

    def run_build(self, reports=None, message="", stream="stdout", code=0):
        files = {name: "<issues/>" for name in REPORTS}
        files.update(reports or {})
        gradle = self.root / "gradlew"
        gradle.write_text(f"""#!{sys.executable}
import sys
from pathlib import Path
Path('tasks').write_text(' '.join(sys.argv[1:]))
for name, xml in {files!r}.items():
    if xml is not None:
        path = Path(name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(xml)
print({message!r}, file=sys.{stream})
sys.exit({code})
""")
        gradle.chmod(0o700)
        return subprocess.run([sys.executable, self.runner], text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

    def test_all_variants_and_no_false_positives(self):
        build = self.run_build(message="0 errors, 0 warnings\n> Task :sample:testReleaseUnitTest FROM-CACHE")
        self.assertEqual(0, build.returncode, build.stdout)
        tasks = (self.root / "tasks").read_text().split()
        for module in ("sample", "net"):
            for variant in ("Debug", "Release"):
                self.assertIn(f":{module}:lint{variant}", tasks)
                self.assertIn(f":{module}:test{variant}UnitTest", tasks)
        for task in (":sample:verifyReleaseDependencies", ":sample:assembleRelease",
                     ":sample:assembleDebug", ":sample:assembleDebugAndroidTest", ":net:assembleDebug",
                     ":net:assembleRelease", ":net:generatePomFileForReleasePublication",
                     "--warning-mode=fail", "--rerun-tasks", "--no-build-cache"):
            self.assertIn(task, tasks)

    def test_lint_rejects_warnings_errors_and_missing_or_broken_reports(self):
        for name in REPORTS:
            cases = [None, "<issues", "<wrong/>"]
            cases.extend(f'<issues><issue id="Example" severity="{severity}"/></issues>'
                         for severity in ("Warning", "Error", "Fatal", "Hint", "Information", "Ignore"))
            for xml in cases:
                with self.subTest(report=name, xml=xml):
                    old = self.root / name
                    old.parent.mkdir(parents=True, exist_ok=True)
                    old.write_text("<issues/>")
                    build = self.run_build({name: xml})
                    self.assertNotEqual(0, build.returncode, build.stdout)
                    self.assertIn(name, build.stdout)

    def test_version_hints_only_match_reviewed_pins_and_catalog_locations(self):
        module = "com.squareup.okhttp3:okhttp"
        hint = ('<issues><issue id="NewerVersionAvailable" severity="Hint" '
                f'message="A newer version of {module} than 4.10.0 is available: 5.5.1">'
                f'<location file="{self.root}/gradle/libs.versions.toml"/></issue></issues>')
        report = REPORTS[2]
        result = self.run_build({report: hint})
        self.assertEqual(0, result.returncode, result.stdout)
        self.assertIn(module, result.stdout)
        for invalid in (hint.replace("4.10.0", "3.12.0"), hint.replace("Hint", "Warning"),
                        hint.replace(module, "example:unexpected"), hint.replace("libs.versions.toml", "other.toml"),
                        hint.replace("NewerVersionAvailable", "Unrelated"), hint.replace("A newer version of", "Invalid")):
            with self.subTest(xml=invalid):
                self.assertNotEqual(0, self.run_build({report: invalid}).returncode)
        self.assertNotEqual(0, self.run_build({REPORTS[0]: hint}).returncode)

    def test_success_exit_does_not_mask_diagnostics(self):
        for stream in ("stdout", "stderr"):
            for message in ("w: file:///Example.kt:1:1 unused parameter",
                            "e: Module was compiled with an incompatible version of Kotlin.",
                            "WARNING:Software Components will not be created automatically",
                            "[WARN] Incremental annotation processing requested, but support is disabled",
                            "[ERROR] Kapt failed",
                            "Warning: SDK XML", "Main.java:42: warning: [deprecation] old method",
                            "WARNING: app.jar: R8: Unexpected reference", "D8: warning: missing type",
                            "Missing class org.example.Provider", "Deprecated Gradle features were used"):
                with self.subTest(stream=stream, diagnostic=message):
                    build = self.run_build(message=message, stream=stream)
                    self.assertNotEqual(0, build.returncode, build.stdout)
                    self.assertIn(message, build.stdout)

    def test_subprocess_failure_is_preserved(self):
        self.assertEqual(7, self.run_build(code=7).returncode)


class NativeLibraryTest(unittest.TestCase):
    def test_r8_does_not_ignore_unrelated_missing_classes_or_turn_off_shrinking(self):
        self.assertTrue(check_security.valid_optional_tls_rules("-dontwarn org.conscrypt.Conscrypt"))
        for rule in ("-dontwarn", "-dontwarn **", "-dontwarn org.conscrypt.**", "-ignorewarnings",
                     "-dontoptimize", "-dontshrink", "-dontwarn com.example.Other"):
            with self.subTest(rule=rule):
                self.assertFalse(check_security.valid_optional_tls_rules("  " + rule + " # comment"))

    @staticmethod
    def elf(*alignments):
        data = bytearray(64 + len(alignments) * 56)
        data[:6] = b"\x7fELF\x02\x01"
        struct.pack_into("<Q", data, 32, 64)
        struct.pack_into("<HH", data, 54, 56, len(alignments))
        for i, alignment in enumerate(alignments):
            struct.pack_into("<I44xQ", data, 64 + 56 * i, 1, alignment)
        return data

    def test_all_load_segments_require_at_least_sixteen_kib(self):
        self.assertTrue(check_security.aligned_elf64(self.elf(16384, 65536)))
        unequal = self.elf(16384)
        struct.pack_into("<Q", unequal, 64 + 16, 4096)
        for bad in (self.elf(), self.elf(16384, 4096), self.elf(17000), unequal, self.elf(16384)[:-1], b""):
            with self.subTest(size=len(bad)):
                self.assertFalse(check_security.aligned_elf64(bad))


class DocumentationTest(unittest.TestCase):
    def test_only_the_pinned_mkdocs_uses_the_v1_build_and_all_warnings_are_fatal(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(build_docs, "ROOT", Path(folder)):
            (Path(folder) / "requirements-docs.txt").write_text("mkdocs==1.6.1\n")
            with patch.object(build_docs, "version", return_value="1.6.1"), patch("subprocess.run") as run:
                build_docs.build("site")
                self.assertIn("--strict", run.call_args.args[0])
                self.assertTrue(run.call_args.kwargs["check"])
                self.assertEqual("1", run.call_args.kwargs["env"]["NO_MKDOCS_2_WARNING"])
            for installed in ("1.6.0", "2.0.0"):
                with patch.object(build_docs, "version", return_value=installed), self.assertRaises(SystemExit):
                    build_docs.build("site")


class WrapperIntegrityTest(unittest.TestCase):
    def validate(self, root):
        with patch.object(check_security, "ROOT", root), patch.object(check_security, "failures", []):
            with redirect_stdout(io.StringIO()):
                check_security.check_wrapper()
            return list(check_security.failures)

    def test_each_pin_is_checked_independently(self):
        original = TOOLS.parent / "gradle/wrapper"
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            wrapper = root / "gradle/wrapper"
            shutil.copytree(original, wrapper)
            self.assertFalse(self.validate(root))
            props = wrapper / "gradle-wrapper.properties"
            valid = props.read_text()
            for field in ("distributionUrl", "distributionSha256Sum"):
                with self.subTest(field=field):
                    props.write_text(valid.replace(field+"=", field+"=wrong"))
                    self.assertTrue(self.validate(root))
            props.write_text(valid)
            jar = wrapper / "gradle-wrapper.jar"
            jar.write_bytes(jar.read_bytes() + b"x")
            self.assertTrue(self.validate(root))


if __name__ == "__main__":
    unittest.main()
