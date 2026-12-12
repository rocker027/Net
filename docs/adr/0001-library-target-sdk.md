# ADR-0001 由應用程式決定 Android 目標版本

已採用。2026-12-12。適用於 Net 函式庫和 sample。

## 背景

舊版 `net` 在函式庫模組宣告 `targetSdk 30`，示範 App 的目標版本是 33。Android Gradle Plugin 升級後，函式庫的目標版本與 App 版號設定已過時。建置工具需要知道函式庫能使用哪些 Android API，執行時的相容行為則由安裝的 App 決定。

## 決策

兩個模組均以 SDK 36 編譯，保留最低支援 API 21。移除 `net` 的 `targetSdk`、`versionCode` 和 `versionName`。函式庫版本由 Maven publication 定義。sample 仍以 API 33 為目標，接入 App 沿用自己的設定。

## 考量過的選項

保留原先設定會繼續使用已棄用的函式庫 DSL。直接提高 sample 的目標版本會引入額外的執行期行為變化，需要另一輪裝置驗收。

## 影響與驗證

- 開發環境使用 JDK 17、Gradle 8.13、Android Gradle Plugin 8.13.1 與 Build Tools 35.0.0。升版時須重新核對 [Gradle 官方校驗值](https://gradle.org/release-checksums/)。
- 建置前請重新同步 Gradle。使用本機 AAR 的專案須自行引入相依套件，清單見[發行說明](../RELEASE.md)。
- `tools/check_integration.py` 用 SDK 36 直接合併本機 AAR，再用 SDK 33 透過發行 POM 解析相依並編譯 Java 和 Kotlin 範例。兩個接入專案皆須保留自己的最低與目標版本及網路政策。
- AppCompat 1.7.1、Startup 1.2.0 和 DocumentFile 1.1.0 的相依圖會要求接入專案至少以 SDK 34 編譯。為保留 SDK 33 接入，選用 AppCompat 1.6.1、Startup 1.1.1 和 DocumentFile 1.0.1。升版時需重新執行 AAR 中繼資料檢查。
- 若建置工具需回退，請一併還原 Wrapper、外掛、版本目錄、兩模組的 Gradle 設定及 CI 環境，再驗證產物。回退不需要變更裝置資料或簽署憑證。
