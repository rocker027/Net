# 發佈與回退（NET-007）

## 座標

```text
com.github.rocker027:Net:3.7.0-compat.3
```

上述座標目前供本機 Maven 發布使用，尚未發布遠端 Tag。使用目前原始碼修正前，須重新建置並發布本機 AAR；歷史 AAR 不包含後續修改。

打 Tag／接 JitPack 前請確認：App **不要**同時依賴 `com.github.liangjingkanji:Net`。

## 本機消費端接入（已產出 AAR）

只需要帶版本號的 AAR 時，在專案根目錄執行 `./gradlew :net:assembleRelease`。
Gradle 會依 Maven 的套件名稱和版本自動產生 `dist/aar/Net-3.7.0-compat.3.aar`，保留原始 AAR，且不會發布至 Maven 倉庫。

若要同時發布到兩個本機 Maven 倉庫，執行以下命令。

```bash
./gradlew :net:assembleRelease \
  :net:publishReleasePublicationToMavenLocal \
  :net:publishReleasePublicationToLocalDistRepository
```

產物位置：

| 用途 | 路徑 |
| --- | --- |
| 原始 AAR | `net/build/outputs/aar/net-release.aar` |
| 帶版本號的 AAR | `dist/aar/Net-3.7.0-compat.3.aar`（自動產生，`dist/` 不入庫） |
| 本地 Maven 倉庫 | `dist/maven/` |
| mavenLocal | `~/.m2/repository/com/github/rocker027/Net/3.7.0-compat.3/` |

### 方式 A：mavenLocal（建議）

消費端 `settings.gradle`／根 `build.gradle`：

```gradle
repositories {
    mavenLocal()
    google()
    mavenCentral()
}
```

```gradle
dependencies {
    implementation 'com.github.rocker027:Net:3.7.0-compat.3'

    // Net 對下列依賴為 compileOnly，消費端必須自行提供
    implementation 'com.squareup.okhttp3:okhttp:4.10.0'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.6.4'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.6.4'
    // 若使用 PageRefresh／StateLayout 聯動才需要
    // implementation 'com.github.liangjingkanji:BRV:1.5.2'
}
```

### 方式 B：指向本倉庫 dist/maven

```gradle
repositories {
    maven { url = uri("/Users/devrune/Documents/code/Net/.worktrees/fix-compat-p0/dist/maven") }
    // 或相對路徑／拷貝後的目錄
}
```

依賴座標同方式 A。

### 方式 C：直接放 AAR（無 POM 傳遞依賴）

```gradle
dependencies {
    implementation files('libs/Net-3.7.0-compat.3.aar')
    implementation 'androidx.documentfile:documentfile:1.0.1'
    implementation 'androidx.startup:startup-runtime:1.1.1'
    implementation 'com.squareup.okhttp3:okhttp:4.10.0'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.6.4'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.6.4'
    implementation 'androidx.appcompat:appcompat:1.6.1'
    implementation 'androidx.lifecycle:lifecycle-runtime-ktx:2.6.2'
}
```

## 目前原始碼的支援矩陣

| 依賴 | 版本 |
| --- | --- |
| OkHttp | 4.10.0（已驗證） |
| Kotlin | 編譯器 2.1.0、語言版本 1.9、JVM 1.8。Net 的 POM 保留 stdlib-jdk8 1.8.10 |
| Coroutines | 1.6.4 |
| compileSdk | Net 與 sample 使用 36。接入檢查分別用 33 解析發行 POM 並編譯呼叫端，以及用 36 合併本機 AAR |
| minSdk | 21。見 [Android 目標版本決策](adr/0001-library-target-sdk.md) |

OkHttp 5.3.2／協程 1.10.2：只在消費端 dc-ned-android 以重建的 AAR 跑過 JVM 單元測試（Robolectric）與 R8 靜態檢查，未在真機與 Release 混淆後執行；本 repo 的宣告及實際單元測試解析版本見上表，不作其他版本的正式承諾。

## AAR 抽查（本機已做）

- Release 建置：`BUILD SUCCESSFUL`
- `classes.jar` **無** `okhttp3.OkHttpUtils`／`okhttp3.internal`
- 含 `NetErrorKind`、`SilentNetErrorHandler`、`NetRequestMeta`、`RequestUrlValidator`、`NetTag.RequestContext`

## 破壞性變更摘要

- 移除對 OkHttp internal API 的依賴；`OkHttpUtils` 已刪除。
- ForceCache／`CacheMode` 強制快取停用（標準 HTTP Cache 仍可用）。
- `Get`／`Post` 恢復結構化併發；取消會 `Call.cancel()`。
- `Request.tags()` 可變 map 已廢棄；請用 Builder `tagOf`／預置 listeners。
- `3.7.0-compat.2`：沒有可用 Base 時，`URLParseException` 改在建立請求時拋出；協程取消會真的中止請求；完整說明見 `COMPAT.md`「3.7.0-compat.2」。
- `3.7.0-compat.3`：新增結果運算子、進度 lambda 與來源標頭；`addOriginHeader` 的 lambda 自身逾時算一般失敗。相對 compat.2 也包含 2026-10-07 之後各節的變更，見 `COMPAT.md`。

詳見根目錄 `COMPAT.md`、`COMPAT-CANCEL.md`、`docs/INTEGRATION.md`。

## 回退

1. App 改回上游 `com.github.liangjingkanji:Net:3.7.0`，或
2. 改用本 fork 前一個 Tag／AAR。

## 建置與驗證

本 fork 沒有設定 CI，下列檢查都在本機執行。Android 建置使用 JDK 17、Android SDK 36、Build Tools 35.0.0、Gradle 8.13 和 Android Gradle Plugin 8.13.1。接入檢查另需安裝 Android SDK 33。請先設定 `JAVA_HOME` 和 `ANDROID_HOME`。

1. 執行 `tools/check_security.py` 核對 [Gradle Wrapper 和發行檔的官方雜湊](https://gradle.org/release-checksums/)與安全設定，再用 `tools/test_build_checks.py` 測試警告偵測與失敗條件。
2. `tools/check_warnings.py` 停用建置快取並強制重跑兩模組的 Debug、Release 單元測試和 Lint。它也會建置 AAR、POM、sample APK 和 Android 測試 APK，並檢查 Release 的完整相依圖。Android 測試 APK 僅編譯。
3. Kotlin 和 Java 編譯器均將警告視為錯誤。接入測試會在暫存專案中注入兩種語言的警告，驗證兩個模組都會拒絕編譯。`tools/check_warnings.py` 另檢查編譯與縮減輸出，清除舊報告並要求四份有效的 Lint XML。即使工具以成功狀態結束，Kotlin metadata 錯誤、Kapt 警告、R8 缺失類別或 Gradle 棄用訊息仍會讓驗收失敗。
4. 執行隔離的權杖刷新、接入和簽署回歸。指令見下方「sample 的簽署與發行檢查」。
5. 文件工作使用 Python 3.12 與 `requirements-docs.txt`。入口先確認目前安裝的 MkDocs 是鎖定的 1.x 版本，才略過 Material 對 2.0 的移轉公告。實際建置仍使用 `mkdocs build --strict --clean`，文件警告會使流程失敗。
6. 正式原始碼不得使用 OkHttp 內部 API。下列指令沒有任何輸出才算通過：`git grep -nE 'import okhttp3\.internal|class OkHttpUtils|getTags\$okhttp|getHeaders\$okhttp|getCache\$okhttp|addLenient\$okhttp' -- ':(top,glob)net/src/main/**/*.kt' ':(top,glob)net/src/main/**/*.java'`

### 套件升版提示與縮減規則

sample 將 `AndroidGradlePluginVersion`、`GradleDependency` 和 `NewerVersionAvailable` 顯示為提示。所有提示都會留在 Lint 報告。驗收僅接受 `tools/check_warnings.py` 中已核對的套件、現用版本、來源檔和升版訊息。其他提示、警告與錯誤一律失敗。更新套件時要一併重驗相容性並更新清單。

- Net 保留既有 OkHttp 與協程公開簽章。AndroidX、Compose、BRV 和測試工具採用這次通過 API 21 相容檢查的組合。更換 Kotlin、AGP 或 Dokka 時要重新驗證兩種建置變體、發行資訊與外部呼叫端。
- sample 使用 Fastjson2 的 Android 版本，搭配 MMKV 1.3 LTS 保留 32 位元與 API 21 支援，詳見 [MMKV Android 說明](https://github.com/Tencent/MMKV/wiki/android_setup)。檢查包括兩個 APK 的 16 KB 封裝對齊與 64 位元 ELF 載入區段。
- sample 使用 Android 系統 TLS。R8 僅對 OkHttp 4.10 選用的 Bouncy Castle JSSE、Conscrypt 與 OpenJSSE 指定九個類別例外。沒有新增 Net 的使用端例外規則。檢查會讀取縮減後的 DEX，核對 Android TLS 實作與 JSON 模型欄位。

本機文件建置使用獨立虛擬環境。

```bash
python3.12 -m venv /tmp/net-docs-venv
/tmp/net-docs-venv/bin/python -m pip install -r requirements-docs.txt
/tmp/net-docs-venv/bin/python tools/build_docs.py
```

本 fork 沒有自動發布流程，不會部署文件、建立 Release 或發布 Maven 套件。

## sample 的簽署與發行檢查

Debug 使用 Android 標準開發金鑰。Release 預設不簽署。需要簽署時，請用本機私密環境或 CI 的機密管理服務同時提供下列四個環境變數。部分設定會使建置失敗。

| 環境變數 | 用途 |
| --- | --- |
| `NET_SAMPLE_STORE_FILE` | 專案外的金鑰庫路徑，建議使用絕對路徑 |
| `NET_SAMPLE_STORE_PASSWORD` | 金鑰庫密碼 |
| `NET_SAMPLE_KEY_ALIAS` | 金鑰別名 |
| `NET_SAMPLE_KEY_PASSWORD` | 金鑰密碼 |

舊版曾將簽署資料和範例 API 憑證納入版控。移除追蹤不會清除 Git 歷史。發布前請由憑證持有人確認共用範圍，依發行平台規則安排輪替，不要再次使用已暴露的憑證。

在沒有設定簽署環境變數的乾淨環境執行下列檢查，請使用上方列出的工具版本。

```sh
python3 tools/check_security.py
python3 tools/test_build_checks.py
python3 tools/check_warnings.py
python3 sample/regression/refresh-token/run.py
python3 tools/check_security.py --artifacts
python3 tools/check_integration.py
git grep -nE 'import okhttp3\.internal|class OkHttpUtils|getTags\$okhttp|getHeaders\$okhttp|getCache\$okhttp|addLenient\$okhttp' -- ':(top,glob)net/src/main/**/*.kt' ':(top,glob)net/src/main/**/*.java'
```

`tools/check_integration.py` 會把本次建置的 AAR 和 POM 放入暫存 Maven 倉庫，以 SDK 33 檢查傳遞相依並編譯 Kotlin 與 Java 使用端。另一個 SDK 36 專案直接載入 AAR。檢查也涵蓋直接與間接引入偵錯套件的拒絕行為，以及未簽署、部分設定與合成測試簽章。請先完成前述建置，準備離線依賴。流程不會安裝或啟動 App。區塊最後的 `git grep` 沒有任何輸出（結束碼 1）才算通過。
