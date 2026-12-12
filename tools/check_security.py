#!/usr/bin/env python3
"""檢查 Net 發行安全契約，失敗時只輸出規則與檔名，不印憑證內容。"""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
failures = []


def check(ok, label):
    print(("PASS " if ok else "FAIL ") + label)
    if not ok:
        failures.append(label)


def check_sources():
    paths = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT).decode().split("\0")
    check(not any(p == "signed" or p.lower().endswith((".jks", ".keystore", ".p12")) for p in paths),
          "M1 簽署金鑰不進 Git")
    gradle = (ROOT / "sample/build.gradle").read_text()
    check(not re.search(r"""(?:storePassword|keyPassword|keyAlias)\s*=?\s*['"]""", gradle)
          and "../signed" not in gradle, "M1 無固定簽署設定")
    check(not re.search(r"""(?m)^\s*(?:api|implementation|releaseImplementation)\s*[('"]+com\.(?:github\.chuckerteam|squareup\.okhttp3:mockwebserver)""", gradle),
          "M14 Release 不引入 Chucker 或 MockWebServer")
    for source in (ROOT / "sample/src").rglob("*.kt"):
        if "test" in source.parts or "androidTest" in source.parts:
            continue
        code = source.read_text()
        if re.search(r"(?i)[?&](?:appkey|sign|token|access_token)=|trustSSLCertificate\(|AES/CBC/|const val (?:KEY|IV)\s*=", code):
            check(False, "M3 移除固定憑證、弱加密與信任全部範例 " + source.name)
    main = ROOT / "sample/src/main/java/com/drake/net/sample"
    check("Api.TIME" in (main / "ui/fragment/TimingRequestFragment.kt").read_text(),
          "M3 計時範例使用本機時間服務")
    check('var token by serialLazy(default = "")' in (main / "constants/UserConfig.kt").read_text(),
          "M3 sample 不預填登入憑證")
    check("addNetworkInterceptor(GlobalHeaderInterceptor(" in (main / "base/App.kt").read_text()
          and "isTrustedOrigin(" in (main / "interceptor/GlobalHeaderInterceptor.kt").read_text()
          and "isTrustedOrigin(" in (main / "interceptor/RefreshTokenInterceptor.kt").read_text(),
          "M4 逐跳註冊來源檢查，實際目的地另以 HTTPS 測試驗證")


def check_manifest(xml, label):
    app = ET.fromstring(xml).find("application")
    check(app is None or all(ANDROID + attr not in app.attrib
                             for attr in ("networkSecurityConfig", "usesCleartextTraffic")),
          "M2 " + label + " 不改寫 App 網路政策")


def check_manifests():
    check_manifest((ROOT / "net/src/main/AndroidManifest.xml").read_bytes(), "library")
    app = ET.parse(ROOT / "sample/src/main/AndroidManifest.xml").find("application")
    check(app.get(ANDROID + "allowBackup") == "false", "M14 停用 sample 備份")
    rules = ET.parse(ROOT / "sample/src/main/res/xml/data_extraction_rules.xml")
    check(app.get(ANDROID + "dataExtractionRules") == "@xml/data_extraction_rules"
          and app.get(ANDROID + "fullBackupContent") == "false"
          and all({"root", "database", "file", "sharedpref", "external"} <=
                  {item.get("domain") for item in rules.findall(backup + "/exclude") if item.get("path") == "."}
                  for backup in ("cloud-backup", "device-transfer")), "M14 排除雲端備份與裝置轉移")
    debug = ET.parse(ROOT / "sample/src/debug/res/xml/demo_network_security_config.xml").getroot()
    check(debug.find("base-config").get("cleartextTrafficPermitted") == "false"
          and len(debug.findall(".//domain-config")) == 1
          and [(d.text, d.get("includeSubdomains")) for d in debug.iter("domain")] == [("127.0.0.1", "false")],
          "M2 Debug 明文只允許本機 127.0.0.1")
    for folder in ("sample/src/main", "sample/src/release", "net/src/main"):
        for policy in (ROOT / folder).glob("res/xml*/*.xml"):
            root = ET.parse(policy).getroot()
            if root.tag == "network-security-config":
                check(not any(e.get("cleartextTrafficPermitted") == "true" for e in root.iter()),
                      "M2 無明文例外 " + str(policy.relative_to(ROOT)))


def check_wrapper():
    # Gradle 官方 7.2 二進位發行檔與 Wrapper，升版時一併核對 release-checksums。
    wrapper = ROOT / "gradle/wrapper"
    props = (wrapper / "gradle-wrapper.properties").read_text().splitlines()
    check([p for p in props if p.strip().startswith("distributionUrl")] ==
          [r"distributionUrl=https\://services.gradle.org/distributions/gradle-7.2-bin.zip"],
          "M14 Gradle distribution 官方來源")
    check([p for p in props if p.strip().startswith("distributionSha256Sum")] ==
          ["distributionSha256Sum=f581709a9c35e9cb92e16f585d2c4bc99b2b1a5f85d2badbd3dc6bff59e1e6dd"],
          "M14 Gradle 7.2 distribution SHA-256")
    check(hashlib.sha256((wrapper / "gradle-wrapper.jar").read_bytes()).hexdigest() ==
          "33ad4583fd7ee156f533778736fa1b4940bd83b433934d1cc4e9f608e99a6a89", "M14 Gradle 7.2 wrapper SHA-256")


def check_apks():
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    aapt = sdk / "build-tools/30.0.3/aapt2"
    for variant in ("debug", "release"):
        apk = ROOT / "sample/build/outputs/apk" / variant / "net-sample.apk"

        def dump(resource):
            return subprocess.check_output([aapt, "dump", "xmltree", "--file", resource, apk], text=True)

        manifest = dump("AndroidManifest.xml")
        check(re.search(r":allowBackup\([^)]*\)=false", manifest)
              and ":dataExtractionRules(" in manifest, "M14 " + variant + " APK 備份設定")
        if variant == "debug":
            config = dump("res/xml/demo_network_security_config.xml")
            check(":networkSecurityConfig(" in manifest and "cleartextTrafficPermitted=false" in config
                  and "includeSubdomains=false" in config and "127.0.0.1" in config,
                  "M2 Debug APK 本機明文例外")
        else:
            check("networkSecurityConfig" not in manifest and "usesCleartextTraffic" not in manifest
                  and "com.chuckerteam" not in manifest, "M2 M14 Release APK 無明文例外與 Chucker")


if __name__ == "__main__":
    check_sources()
    check_manifests()
    check_wrapper()
    if "--artifacts" in sys.argv:
        check_apks()
        with ZipFile(ROOT / "net/build/outputs/aar/net-release.aar") as aar:
            check_manifest(aar.read("AndroidManifest.xml"), "Release AAR")
            check("res/xml/network_security_config.xml" not in aar.namelist(), "M2 AAR 不含全域網路設定資源")
        release = ROOT / "sample/build/intermediates/merged_manifest/release/AndroidManifest.xml"
        xml = release.read_text()
        check_manifest(xml, "sample Release")
        check("com.chuckerteam" not in xml, "M14 Release Manifest 移除 Chucker")
    sys.exit(1 if failures else 0)
