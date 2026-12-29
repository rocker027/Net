#!/usr/bin/env python3
"""離線驗證 AAR 合併、Kotlin 與 Java 呼叫及 sample 簽署。先建置 Release AAR、POM 和未簽署的 sample APK。"""
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

from check_warnings import DIAGNOSTIC

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
TOOLS = SDK / "build-tools/35.0.0"
APK = "sample/build/outputs/apk/release/net-sample.apk"
ANDROID = "{http://schemas.android.com/apk/res/android}"


def verify(condition, description):
    if not condition:
        raise SystemExit("FAIL " + description)
    print("PASS " + description, flush=True)


def run(*args, env=None, required=True):
    result = subprocess.run(args, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if required and result.returncode:
        # 不列印可能含有憑證的 Gradle、keytool 或 apksigner 原始輸出。
        raise SystemExit(f"FAIL {Path(args[0]).name} exit {result.returncode}")
    if required and Path(args[0]).name == "gradlew":
        verify(not any(DIAGNOSTIC.search(line) for line in result.stdout.decode(errors="replace").splitlines()),
               "獨立 Gradle 建置無編譯或縮減警告")
    return result


def create_consumer(root, name, policy, compile_sdk):
    client = root / name
    main = client / "src/main"
    main.mkdir(parents=True)
    attribute = 'android:networkSecurityConfig="@xml/client_policy"' if policy else ""
    if policy:
        xml = main / "res/xml/client_policy.xml"
        xml.parent.mkdir(parents=True)
        xml.write_text('<network-security-config><base-config cleartextTrafficPermitted="false"/></network-security-config>')
    (main / "AndroidManifest.xml").write_text(
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
        f'<application {attribute}/></manifest>'
    )
    (client / "build.gradle").write_text("""apply plugin: 'com.android.application'
android {
    namespace = "example." + project.name
    compileSdk = %d
    defaultConfig {
        minSdk = 21
        targetSdk = 33
    }
}
""" % compile_sdk)


def add_consumer_sources(client):
    # 用本次 POM 解析實際傳遞相依，避免測試手寫一份與發行內容不同的版本清單。
    pom = ROOT / "net/build/publications/release/pom-default.xml"
    project = ET.parse(pom)
    group, name, version, packaging = (project.findtext("{*}" + key) for key in
                                      ("groupId", "artifactId", "version", "packaging"))
    verify((group, name, version, packaging) == ("com.github.rocker027", "Net", "3.7.0-compat.3", "aar"),
           "Release POM 座標及格式正確")
    versioned_aar = ROOT / "dist/aar" / f"{name}-{version}.aar"
    verify(versioned_aar.is_file() and versioned_aar.read_bytes() == (client.parent / "net-release.aar").read_bytes(),
           "版本化 AAR 檔名符合 Release POM，內容與原始 AAR 相同")
    dependencies = {(item.findtext("{*}groupId"), item.findtext("{*}artifactId"), item.findtext("{*}scope"))
                    for item in project.findall("{*}dependencies/{*}dependency")}
    verify(dependencies == {
        ("org.jetbrains.kotlin", "kotlin-stdlib-jdk8", "compile"),
        ("androidx.appcompat", "appcompat", "runtime"),
        ("androidx.documentfile", "documentfile", "runtime"),
        ("androidx.startup", "startup-runtime", "runtime"),
        ("androidx.lifecycle", "lifecycle-runtime-ktx", "runtime"),
    }, "Release POM 包含完整的編譯與執行期相依")
    module = client / "repo" / group.replace(".", "/") / name / version
    module.mkdir(parents=True)
    shutil.copyfile(pom, module / f"{name}-{version}.pom")
    shutil.copyfile(versioned_aar, module / versioned_aar.name)
    shutil.copytree(ROOT / "tools/consumer", client / "src/main/java")
    with (client / "build.gradle").open("a") as build:
        build.write("""apply plugin: 'kotlin-android'
repositories {
    exclusiveContent {
        forRepository {
            maven {
                url = uri("repo")
                metadataSources {
                    mavenPom()
                    ignoreGradleMetadataRedirection()
                }
            }
        }
        filter { includeModule("com.github.rocker027", "Net") }
    }
}
android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8
    }
}
dependencies {
    implementation '%s:%s:%s'
    implementation libs.okhttp.client
    implementation libs.coroutines.core
    implementation libs.coroutines.android
}
""" % (group, name, version))


def check_consumer(root, name, policy):
    build = root / name / "build/intermediates"
    xml = ET.parse(build / "merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
    sdk = xml.find("uses-sdk")
    verify(sdk.get(ANDROID + "minSdkVersion") == "21" and sdk.get(ANDROID + "targetSdkVersion") == "33",
           name + " 保留 App 的最低與目標 SDK")
    app = xml.find("application")
    permissions = {item.get(ANDROID + "name") for item in xml.findall("uses-permission")}
    verify("android.permission.INTERNET" in permissions and
           "android.permission.ACCESS_NETWORK_STATE" not in permissions and
           any(item.get(ANDROID + "name") == "com.drake.net.internal.NetInitializer"
               for item in app.iter("meta-data")), name + " 已合併 Net 且未增加網路狀態權限")
    verify(app.get(ANDROID + "networkSecurityConfig") == ("@xml/client_policy" if policy else None)
           and ANDROID + "usesCleartextTraffic" not in app.attrib, name + " 保留 App 的網路政策")
    resources, = (build / "linked_resources_binary_format/debug").rglob("*.ap_")
    packed = run(TOOLS / "aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", resources).stdout
    verify((b":networkSecurityConfig(" in packed) == policy and b"usesCleartextTraffic" not in packed,
           name + " 打包後網路政策一致")


def check_compiler_warning_rejection(root, gradle, env):
    # 兩個變體互不相依，確保核心編譯失敗不會跳過 sample 的負例。
    targets = (("net", "Debug"), ("sample", "Release"))
    probes = (
        ("Kotlin", "kt", '@Deprecated("fixture") fun obsolete() = Unit\nfun trigger() = obsolete()\n'),
        ("JavaWithJavac", "java", """class WarningProbe {
    static void accept(Object... values) {}
    void trigger() { accept(new String[0]); }
}
"""),
    )
    for compiler, extension, source in probes:
        tasks, paths = [], []
        for module, variant in targets:
            probe = root / module / "src" / variant.lower() / "java" / f"WarningProbe.{extension}"
            probe.parent.mkdir(parents=True, exist_ok=True)
            probe.write_text(source)
            paths.append(probe)
            tasks.append(f":{module}:compile{variant}{compiler}")
        result = run(*gradle, "--continue", *tasks, env=env, required=False)
        for path, task in zip(paths, tasks):
            path.unlink()
            relative = path.relative_to(root).as_posix().encode()
            warned = any(relative in line and (line.startswith(b"w: ") or b": warning:" in line)
                         for line in result.stdout.splitlines())
            verify(result.returncode != 0 and f"> Task {task} FAILED".encode() in result.stdout
                   and warned and b"-Werror" in result.stdout,
                   task + " 直接拒絕編譯警告")


def check_debug_dependency_rejection(root, gradle, env):
    # 僅在暫存專案中加入測試用的間接相依，使用與 CI 相同的正式檢查。
    carrier = root / "carrier"
    carrier.mkdir()
    (carrier / "build.gradle").write_text("""apply plugin: 'java-library'
dependencies { api libs.okhttp.mock }
""")
    with (root / "settings.gradle").open("a") as settings:
        settings.write("include ':carrier'\n")
    with (root / "sample/build.gradle").open("a") as sample:
        sample.write("""
dependencies {
    switch (providers.gradleProperty("fixture").orNull) {
        case 'direct': releaseImplementation libs.okhttp.mock; break
        case 'transitive': releaseImplementation project(':carrier'); break
    }
}
""")
    for kind in ("direct", "transitive"):
        result = run(*gradle, ":sample:verifyReleaseDependencies", "-Pfixture=" + kind, env=env, required=False)
        verify(result.returncode != 0 and b"Debug-only dependencies in sample Release" in result.stdout
               and b"mockwebserver" in result.stdout, kind + " 偵錯相依會被 Release 拒絕")


def main():
    env = {k: v for k, v in os.environ.items() if not k.startswith("NET_SAMPLE_")}
    signature = run(TOOLS / "apksigner", "verify", ROOT / APK, env=env, required=False)
    verify(signature.returncode != 0 and b"Missing META-INF/MANIFEST.MF" in signature.stdout,
           "無簽署設定時 Release APK 未簽署")
    with tempfile.TemporaryDirectory(prefix="net-consumer-") as temp:
        root = Path(temp)
        for relative in ("build.gradle", "gradle.properties", "gradle/libs.versions.toml",
                         "net/build.gradle", "net/consumer-rules.pro",
                         "sample/build.gradle", "sample/proguard-rules.pro"):
            (root / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / relative, root / relative)
        for relative in ("net/src/main", "sample/src/main", "sample/src/release"):
            shutil.copytree(ROOT / relative, root / relative)
        shutil.copyfile(ROOT / "net/build/outputs/aar/net-release.aar", root / "net-release.aar")
        (root / "settings.gradle").write_text("include ':net', ':sample', ':bare', ':custom'\n")
        create_consumer(root, "bare", False, compile_sdk=36)
        with (root / "bare/build.gradle").open("a") as build:
            build.write("dependencies { implementation files('../net-release.aar') }\n")
        create_consumer(root, "custom", True, compile_sdk=33)
        add_consumer_sources(root / "custom")
        gradle = [ROOT / "gradlew", "--offline", "--warning-mode=fail", "--console=plain",
                  "--no-configuration-cache", "--no-build-cache", "--max-workers=3", "-p", root]
        run(*gradle, ":bare:processDebugResources", ":custom:checkDebugAarMetadata",
            ":custom:compileDebugJavaWithJavac", env=env)
        verify((root / "custom/build/intermediates/aar_metadata_check").is_dir(),
               "SDK 33 接入端通過 Release POM 與 AAR 相依檢查")
        check_consumer(root, "bare", False)
        check_consumer(root, "custom", True)
        output = root / "custom/build"
        for name in ("KotlinConsumerKt", "JavaConsumer"):
            verify(any(output.rglob(f"example/custom/{name}.class")), name + " 成功使用 Release AAR 編譯")

        check_compiler_warning_rejection(root, gradle, env)
        check_debug_dependency_rejection(root, gradle, env)
        alias = secrets.token_hex(10)
        partial = run(*gradle, ":sample:assembleRelease", env=dict(env, NET_SAMPLE_KEY_ALIAS=alias),
                      required=False)
        verify(partial.returncode != 0 and b"Incomplete NET_SAMPLE_ signing configuration" in partial.stdout
               and alias.encode() not in partial.stdout, "不完整簽署設定拒絕建置且未輸出設定值")
        password = secrets.token_urlsafe(24)
        store = root / "fixture.p12"
        env.update(NET_SAMPLE_STORE_FILE=str(store), NET_SAMPLE_STORE_PASSWORD=password,
                   NET_SAMPLE_KEY_ALIAS=alias, NET_SAMPLE_KEY_PASSWORD=password)
        keytool = Path(env["JAVA_HOME"]) / "bin/keytool"
        key = ["-keystore", store, "-storetype", "PKCS12", "-storepass:env", "NET_SAMPLE_STORE_PASSWORD",
               "-alias", alias]
        run(keytool, "-genkeypair", *key, "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "2", "-dname", "CN=Temporary Test", env=env)
        cert = run(keytool, "-exportcert", *key, env=env).stdout
        result = run(*gradle, ":sample:assembleRelease", env=env)
        verify(password.encode() not in result.stdout and alias.encode() not in result.stdout,
               "完整簽署設定未印出密碼或別名")
        signed = run(TOOLS / "apksigner", "verify", "--print-certs", root / APK, env=env)
        verify(hashlib.sha256(cert).hexdigest().encode() in signed.stdout,
               "APK 通過簽章驗證且只使用本次合成憑證")


if __name__ == "__main__":
    main()
