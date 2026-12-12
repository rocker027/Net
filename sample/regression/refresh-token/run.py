#!/usr/bin/env python3
"""用正式攔截器執行隔離回歸，只使用本機依賴與回環測試服務。"""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
sys.path.insert(0, str(REPO / "tools"))
from check_warnings import DIAGNOSTIC

with tempfile.TemporaryDirectory(prefix="net-refresh-token-") as temporary:
    root = Path(temporary)
    (root / "settings.gradle").write_text("rootProject.name = 'net-refresh-token'\n")
    (root / "gradle").mkdir()
    shutil.copyfile(REPO / "gradle/libs.versions.toml", root / "gradle/libs.versions.toml")
    sources = root / "src/main/kotlin"
    sources.mkdir(parents=True)
    original = REPO / "sample/src/main/java/com/drake/net/sample/interceptor"
    for filename in ("RefreshTokenInterceptor.kt", "TrustedOrigin.kt", "GlobalHeaderInterceptor.kt"):
        shutil.copyfile(original / filename, sources / filename)
    for stub in HERE.glob("*.kt"):
        shutil.copyfile(stub, sources / stub.name)
    (root / "build.gradle").write_text("""buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath libs.kotlin.gradle }
}
apply plugin: 'org.jetbrains.kotlin.jvm'
apply plugin: 'application'
repositories { mavenCentral() }
dependencies {
    implementation libs.okhttp.client
    implementation libs.okhttp.tls
    implementation libs.okhttp.mock
}
application { mainClass = 'SampleRegressionKt' }
""")
    command = [REPO / "gradlew", "--offline", "--warning-mode=fail", "--console=plain", "-p", root, "run"]
    run = subprocess.run(command, cwd=REPO, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    print(run.stdout, end="")
    if run.returncode or any(DIAGNOSTIC.search(line) for line in run.stdout.splitlines()):
        raise SystemExit(run.returncode or 1)
