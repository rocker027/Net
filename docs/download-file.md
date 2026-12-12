泛型改为`File`即可

```kotlin
scopeNetLife {
    val file = Get<File>(Api.DOWNLOAD).await()
}
```

## 下载选项

丰富的下载定制方案, 并且在不断更新

```kotlin
scopeNetLife {
    val file =
        Get<File>("https://github.com/liangjingkanji/Net/releases/latest/download/net-sample.apk") {
            setDownloadFileName("net.apk")
            setDownloadDir(requireContext().filesDir)
            setDownloadMd5Verify()
        }.await()
}
```

| 配置选项                    | 描述                                                         |
| --------------------------- | ------------------------------------------------------------ |
| addDownloadListener         | [下载进度监听器](progress.md)                                |
| setDownloadFileName         | 下载文件名                                                   |
| setDownloadDir              | 下载目录  |
| setDownloadMd5Verify        | 下载文件MD5校验 |
| setDownloadFileNameConflict | 下载文件同名冲突解决 |
| setDownloadFileNameDecode   | 文件名Url解码中文 |
| setDownloadTempFile | 預設啟用，下載完成再移至目標路徑 |

下載預設在同一個目錄建立專用暫存檔。中斷、失敗或接收長度與已知長度不符時清除該次輸出，保留既有檔案。使用 `setDownloadTempFile(false)` 可明確改為直接寫入，此時中斷可能留下部分檔案或覆蓋舊內容。跨行程寫入相同目標時，仍需由應用程式協調。

`setDownloadMd5Verify` 只比對既有檔案與伺服器的 `Content-MD5`，不驗證新下載內容的完整性或來源。

## 重复下载

防止重复下载有以下方式

| 函数     | 描述                                                      |
| -------- | --------------------------------------------------------- |
| 文件判断 | 判断本地是否存在同名文件                                  |
| 缓存模式 | 开启缓存, 占用设备两份空间(缓存/下载成功文件都占空间)     |
| MD5校验  | 服务器返回`Content-MD5`, 客户端开启`setDownloadMd5Verify` |
