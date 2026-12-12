# 通知欄示範

sample 僅在 Debug 引入 [Chucker](https://github.com/ChuckerTeam/chucker)。它只觀察沒有額外標頭、查詢、登入資訊與請求內容的本機 `GET /text` 範例，並遮蔽 `Authorization`、`Cookie`、`Set-Cookie` 和 `token`。

Release 不引入 Chucker 或 MockWebServer。正式流量、帳號資料、上傳檔案和不可信的外部網址不應交給通知欄記錄器。

只需要方法、狀態碼或耗時時，可以使用[內建請求摘要](log-recorder.md)。
