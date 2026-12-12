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
] + [":sample:verifyReleaseDependencies", ":net:generatePomFileForReleasePublication", ":net:assembleRelease",
     ":net:assembleDebug", ":sample:assembleDebug", ":sample:assembleDebugAndroidTest", ":sample:assembleRelease"]
REPORTS = [Path(module) / f"build/reports/lint-results-{variant}.xml"
           for module in ("net", "sample") for variant in ("debug", "release")]
# 部分工具即使列出診斷仍回傳 0，例如舊 Lint 的 Kotlin metadata 錯誤。
DIAGNOSTIC = re.compile(
    r"^\s*(?:[we]:\s|\[(?:warn(?:ing)?|error)\]|(?:warning|error)\s*:|(?:D8|R8):\s*(?:warning|error)\b"
    r"|missing class |deprecated gradle features were used|.+ has been deprecated\.)"
    r"|:\d+:\s*warning:", re.IGNORECASE
)

# 只接受下列已驗收組合的新版通知。變更現用版本時須重驗相容性。
# 這裡獨立列出版本，避免調低版本後檢查也跟著自動放行。
REVIEWED = {
    "Gradle": "8.13",
    "com.android.tools.build:gradle": "8.13.1",
    "org.jetbrains.kotlin:kotlin-stdlib-jdk8": "1.8.10",
    "org.jetbrains.dokka:dokka-gradle-plugin": "1.9.20",
    "org.robolectric:robolectric": "4.10.3",
    "com.github.liangjingkanji:BRV": "1.5.2",
    "androidx.appcompat:appcompat": "1.6.1",
    "androidx.startup:startup-runtime": "1.1.1",
    "androidx.documentfile:documentfile": "1.0.1",
    "androidx.compose.material:material": "1.4.3",
    "androidx.compose.ui:ui": "1.4.3",
    "com.google.android.material:material": "1.12.0",
    "com.alibaba.fastjson2:fastjson2": "2.0.66.android5",
    "com.tencent:mmkv-static": "1.3.17",
    **{f"androidx.lifecycle:lifecycle-{key}": "2.6.2" for key in ("runtime-compose", "runtime-ktx", "viewmodel-ktx")},
    **{f"org.jetbrains.kotlin:{key}": "2.1.0" for key in (
        "kotlin-gradle-plugin", "compose-compiler-gradle-plugin", "kotlin-reflect", "kotlin-serialization", "kotlin-stdlib")},
    **{f"com.squareup.okhttp3:{key}": "4.10.0" for key in ("okhttp", "mockwebserver", "okhttp-tls")},
    **{f"org.jetbrains.kotlinx:kotlinx-coroutines-{key}": "1.6.4" for key in ("core", "android", "test")},
    **{f"org.jetbrains.kotlinx:kotlinx-serialization-{key}": "1.6.3" for key in ("json", "protobuf")},
}


def reviewed_hint(report, issue):
    if report.parts[0] != "sample" or issue.tag != "issue" or issue.get("severity") != "Hint":
        return False
    match = re.fullmatch(r"A newer version of (\S+) than (\S+) is available: \d.*", issue.get("message", ""))
    location = issue.find("location")
    if not match or location is None:
        return False
    module, version = match.groups()
    if REVIEWED.get(module) != version:
        return False
    if module in ("Gradle", "com.android.tools.build:gradle"):
        if issue.get("id") != "AndroidGradlePluginVersion":
            return False
    elif issue.get("id") not in ("NewerVersionAvailable", "GradleDependency"):
        return False
    source = "wrapper/gradle-wrapper.properties" if module == "Gradle" else "libs.versions.toml"
    return Path(location.get("file", "")).resolve() == ROOT / "gradle" / source


def lint_passed(report):
    try:
        issues = ET.parse(ROOT / report).getroot()
    except (OSError, ET.ParseError) as exc:
        print(f"FAIL {report} {exc}")
        return False
    if issues.tag != "issues":
        print(f"FAIL {report} 非 Lint 報告")
        return False
    passed = True
    for issue in issues:
        if reviewed_hint(report, issue):
            print(f"INFO {report} {issue.get('message')}")
        else:
            print(f"FAIL {report} {issue.get('id')} {issue.get('message')}")
            passed = False
    return passed


def main():
    # 先移除上一次的報表，避免任務漏跑時沿用舊結果。
    for report in REPORTS:
        (ROOT / report).unlink(missing_ok=True)
    command = [ROOT / "gradlew", "--no-daemon", "--console=plain", "--warning-mode=fail",
               "--stacktrace", "--max-workers=3", "--rerun-tasks", "--no-build-cache", *TASKS]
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
