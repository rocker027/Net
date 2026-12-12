#!/usr/bin/env python3
"""檢查 Net 發行安全契約，失敗時只輸出規則與檔名，不印憑證內容。"""
import hashlib
import os
from pathlib import Path
import re
import struct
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
    rules = (ROOT / "sample/proguard-rules.pro").read_text()
    check(valid_optional_tls_rules(rules) and "minifyEnabled = true" in gradle,
          "保留 Release 縮減，只允許 OkHttp 選用的 TLS 類別例外")
    check(not re.search(r"""(?:storePassword|keyPassword|keyAlias)\s*=?\s*['"]""", gradle)
          and "../signed" not in gradle, "M1 無固定簽署設定")
    check(not re.search(r"""(?m)^\s*(?:api|implementation|releaseImplementation)\s*[(\s]*(?:libs\.okhttp\.mock\b|['"]com\.(?:github\.chuckerteam|squareup\.okhttp3:mockwebserver))""", gradle),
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


def valid_optional_tls_rules(rules):
    optional = {
        "org.bouncycastle.jsse.BCSSLParameters", "org.bouncycastle.jsse.BCSSLSocket",
        "org.bouncycastle.jsse.provider.BouncyCastleJsseProvider", "org.conscrypt.Conscrypt",
        "org.conscrypt.Conscrypt$Version", "org.conscrypt.ConscryptHostnameVerifier",
        "org.openjsse.javax.net.ssl.SSLParameters", "org.openjsse.javax.net.ssl.SSLSocket",
        "org.openjsse.net.ssl.OpenJSSE",
    }
    for line in rules.splitlines():
        rule = line.partition("#")[0].strip()
        if rule.startswith(("-ignorewarnings", "-dontshrink", "-dontoptimize")):
            return False
        if rule.startswith("-dontwarn") and rule.removeprefix("-dontwarn").strip() not in optional:
            return False
    return True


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
    # Gradle 官方 8.13 二進位發行檔與 Wrapper，升版時一併核對 release-checksums。
    wrapper = ROOT / "gradle/wrapper"
    props = (wrapper / "gradle-wrapper.properties").read_text().splitlines()
    check([p for p in props if p.strip().startswith("distributionUrl")] ==
          [r"distributionUrl=https\://services.gradle.org/distributions/gradle-8.13-bin.zip"],
          "M14 Gradle distribution 官方來源")
    check([p for p in props if p.strip().startswith("distributionSha256Sum")] ==
          ["distributionSha256Sum=20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78"],
          "M14 Gradle 8.13 distribution SHA-256")
    check(hashlib.sha256((wrapper / "gradle-wrapper.jar").read_bytes()).hexdigest() ==
          "81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f", "M14 Gradle 8.13 wrapper SHA-256")


def aligned_elf64(data):
    """核對 Android 64 位元 ELF 的每一段 PT_LOAD，包含壓縮在 APK 裡的程式庫。"""
    if len(data) < 64 or data[:6] != b"\x7fELF\x02\x01":
        return False
    start, = struct.unpack_from("<Q", data, 32)
    stride, count = struct.unpack_from("<HH", data, 54)
    if start < 64 or stride < 56 or start + stride * count > len(data):
        return False
    found = False
    for index in range(count):
        kind, offset, address, align = struct.unpack_from("<I4xQQ24xQ", data, start + index * stride)
        if kind == 1:
            found = True
            if align < 16384 or align & (align - 1) or (address - offset) % align:
                return False
    return found


def check_apks():
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    aapt = sdk / "build-tools/35.0.0/aapt2"
    for variant in ("debug", "release"):
        apk = ROOT / "sample/build/outputs/apk" / variant / "net-sample.apk"
        check(subprocess.run([aapt.with_name("zipalign"), "-c", "-P", "16", "4", apk]).returncode == 0,
              variant + " APK 16 KB 封裝對齊")
        with ZipFile(apk) as archive:
            native = [path for path in archive.namelist() if re.fullmatch(r"lib/(arm64-v8a|x86_64)/[^/]+\.so", path)]
            check(all(f"lib/{abi}/libmmkv.so" in archive.namelist()
                      for abi in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")),
                  variant + " 保留 MMKV 的四種 ABI")
            check(bool(native) and all(aligned_elf64(archive.read(path)) for path in native),
                  variant + " 64 位元原生程式庫的載入區段均已對齊 16 KB")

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
            check("android.permission.POST_NOTIFICATIONS" not in manifest, "Release APK 不索取通知權限")
            dex = subprocess.check_output([aapt.with_name("dexdump"), apk], text=True, errors="replace")
            for name, fields in (
                ("GameModel", {"total", "list"}),
                ("GameModel$Data", {"id", "img", "name", "label", "price", "initialPrice", "grade", "discount", "endTime"}),
            ):
                descriptor = "Lcom/drake/net/sample/model/" + name + ";"
                body = dex.partition(f"Class descriptor  : '{descriptor}'")[2].partition("Class descriptor")[0]
                instance = body.partition("Instance fields")[2].partition("Direct methods")[0]
                check(fields <= set(re.findall(r"name\s*:\s*'([^']+)'", instance)),
                      "Release APK 保留 " + name + " 反射欄位")
            check(all(f"Class descriptor  : 'Lokhttp3/internal/platform/{name};'" in dex
                      for name in ("AndroidPlatform", "Android10Platform")),
                  "Release APK 保留 Android TLS 實作")


if __name__ == "__main__":
    check_sources()
    check_manifests()
    check_wrapper()
    if "--artifacts" in sys.argv:
        check_apks()
        with ZipFile(ROOT / "net/build/outputs/aar/net-release.aar") as aar:
            check_manifest(aar.read("AndroidManifest.xml"), "Release AAR")
            sdk = ET.fromstring(aar.read("AndroidManifest.xml")).find("uses-sdk")
            check(sdk.get(ANDROID + "minSdkVersion") == "21" and ANDROID + "targetSdkVersion" not in sdk.attrib,
                  "Release AAR 要求 API 21，目標版本由 App 決定")
            check("res/xml/network_security_config.xml" not in aar.namelist(), "M2 AAR 不含全域網路設定資源")
        release = ROOT / "sample/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml"
        xml = release.read_text()
        check_manifest(xml, "sample Release")
        check("com.chuckerteam" not in xml, "M14 Release Manifest 移除 Chucker")
    sys.exit(1 if failures else 0)
