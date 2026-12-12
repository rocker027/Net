#!/usr/bin/env python3
"""離線驗證 AAR 合併、Kotlin 與 Java 呼叫及 sample 簽署。先建置 Release AAR 和未簽署的 sample APK。"""
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
TOOLS = SDK / "build-tools/30.0.3"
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
    return result


def create_consumer(root, name, policy):
    client = root / name
    main = client / "src/main"
    main.mkdir(parents=True)
    attribute = 'android:networkSecurityConfig="@xml/client_policy"' if policy else ""
    if policy:
        xml = main / "res/xml/client_policy.xml"
        xml.parent.mkdir(parents=True)
        xml.write_text('<network-security-config><base-config cleartextTrafficPermitted="false"/></network-security-config>')
    (main / "AndroidManifest.xml").write_text(
        f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="example.{name}">'
        f'<application {attribute}/></manifest>'
    )
    (client / "build.gradle").write_text("""apply plugin: 'com.android.application'
android {
    compileSdkVersion 33
    defaultConfig {
        minSdkVersion 21
        targetSdkVersion 33
    }
}
dependencies { implementation files('../net-release.aar') }
""")


def add_consumer_sources(client):
    # 本機 AAR 沒有 Maven 相依資料，補上 Net 的 lifecycle 及呼叫方提供的相依。
    shutil.copytree(ROOT / "tools/consumer", client / "src/main/java")
    with (client / "build.gradle").open("a") as build:
        build.write("""apply plugin: 'kotlin-android'
android {
    kotlinOptions { jvmTarget = "1.8" }
    compileOptions {
        sourceCompatibility JavaVersion.VERSION_1_8
        targetCompatibility JavaVersion.VERSION_1_8
    }
}
dependencies {
    implementation "androidx.lifecycle:lifecycle-runtime-ktx:2.6.2"
    implementation "com.squareup.okhttp3:okhttp:$okhttp_version"
    implementation "org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutine_version"
}
""")


def check_consumer(root, name, policy):
    build = root / name / "build/intermediates"
    xml = ET.parse(build / "merged_manifest/debug/AndroidManifest.xml")
    app = xml.find("application")
    permissions = {item.get(ANDROID + "name") for item in xml.findall("uses-permission")}
    verify("android.permission.INTERNET" in permissions and
           "android.permission.ACCESS_NETWORK_STATE" not in permissions and
           any(item.get(ANDROID + "name") == "com.drake.net.internal.NetInitializer"
               for item in app.iter("meta-data")), name + " 已合併 Net 且未增加網路狀態權限")
    verify(app.get(ANDROID + "networkSecurityConfig") == ("@xml/client_policy" if policy else None)
           and ANDROID + "usesCleartextTraffic" not in app.attrib, name + " 保留 App 的網路政策")
    resources = next((build / "processed_res/debug").rglob("*.ap_"))
    packed = run(TOOLS / "aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", resources).stdout
    verify((b":networkSecurityConfig(" in packed) == policy and b"usesCleartextTraffic" not in packed,
           name + " 打包後網路政策一致")


def main():
    env = {k: v for k, v in os.environ.items() if not k.startswith("NET_SAMPLE_")}
    signature = run(TOOLS / "apksigner", "verify", ROOT / APK, env=env, required=False)
    verify(signature.returncode != 0 and b"Missing META-INF/MANIFEST.MF" in signature.stdout,
           "無簽署設定時 Release APK 未簽署")
    with tempfile.TemporaryDirectory(prefix="net-consumer-") as temp:
        root = Path(temp)
        for relative in ("build.gradle", "gradle.properties", "net/build.gradle", "net/consumer-rules.pro",
                         "sample/build.gradle", "sample/proguard-rules.pro"):
            (root / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / relative, root / relative)
        for relative in ("net/src/main", "sample/src/main", "sample/src/release"):
            shutil.copytree(ROOT / relative, root / relative)
        shutil.copyfile(ROOT / "net/build/outputs/aar/net-release.aar", root / "net-release.aar")
        (root / "settings.gradle").write_text("include ':net', ':sample', ':bare', ':custom'\n")
        create_consumer(root, "bare", False)
        create_consumer(root, "custom", True)
        add_consumer_sources(root / "custom")
        gradle = [ROOT / "gradlew", "--offline", "-p", root]
        run(*gradle, ":bare:processDebugResources", ":custom:compileDebugJavaWithJavac", env=env)
        check_consumer(root, "bare", False)
        check_consumer(root, "custom", True)
        output = root / "custom/build"
        for name in ("KotlinConsumerKt", "JavaConsumer"):
            verify(any(output.rglob(f"example/custom/{name}.class")), name + " 成功使用 Release AAR 編譯")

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
