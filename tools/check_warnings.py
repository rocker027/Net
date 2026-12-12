#!/usr/bin/env python3
"""執行兩個變體的 Gradle 驗收，檢查診斷與本次 Lint 產物。"""
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TASKS = [
    f":{module}:{task}"
    for module in ("net", "sample")
    for task in ("testDebugUnitTest", "testReleaseUnitTest", "lintDebug", "lintRelease")
] + [":sample:verifyReleaseDependencies", ":net:assembleRelease",
     ":sample:assembleDebug", ":sample:assembleRelease"]
REPORTS = [Path(module) / f"build/reports/lint-results-{variant}.xml"
           for module in ("net", "sample") for variant in ("debug", "release")]
# 部分工具即使列出診斷仍回傳 0，例如舊 Lint 的 Kotlin metadata 錯誤。
DIAGNOSTIC = re.compile(
    r"^\s*(?:[we]:\s|(?:warning|error)\s*:|(?:D8|R8):\s*(?:warning|error)\b"
    r"|missing class |deprecated gradle features were used|.+ has been deprecated\.)"
    r"|:\d+:\s*warning:", re.IGNORECASE
)


def lint_passed(report):
    try:
        issues = ET.parse(ROOT / report).getroot()
    except (OSError, ET.ParseError) as exc:
        print(f"FAIL {report} {exc}")
        return False
    if issues.tag != "issues":
        print(f"FAIL {report} 非 Lint 報告")
        return False
    failures = [item for item in issues if item.get("severity") not in ("Information", "Ignore")]
    for issue in failures:
        print(f"FAIL {report} {issue.get('id')} {issue.get('message')}")
    return not failures


def main():
    # 只移除報表，保留增量建置與 Gradle 驗證過的快取。
    for report in REPORTS:
        (ROOT / report).unlink(missing_ok=True)
    command = [ROOT / "gradlew", "--no-daemon", "--console=plain", "--warning-mode=fail",
               "--stacktrace", *TASKS]
    diagnostics = 0
    with subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace") as gradle:
        for line in gradle.stdout:
            print(line, end="", flush=True)
            if DIAGNOSTIC.search(line):
                diagnostics += 1
    if gradle.returncode:
        return gradle.returncode
    passed = [lint_passed(report) for report in REPORTS]
    print(f"Gradle 診斷 {diagnostics} 行，Lint 通過 {sum(passed)}/{len(REPORTS)}")
    return int(bool(diagnostics) or not all(passed))


if __name__ == "__main__":
    raise SystemExit(main())
