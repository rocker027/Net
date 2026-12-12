package com.drake.net.request;

import com.drake.net.Net;
import com.drake.net.tag.NetTag;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import okhttp3.Request;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Java 攔截器透過 OkHttp 的公開 tag API 讀取 Kotlin 包裝型別。 */
public class RequestTagInteropTest {
    @Test public void publicSettersProduceReadableTagsAfterRebuilding() {
        UrlRequest request = Net.get("https://example.test/file");
        request.setId("single");
        request.setGroup("group");
        request.setCacheKey("key");
        request.setCacheValidTime(3L, TimeUnit.SECONDS);
        request.setDownloadDir("folder");
        request.setDownloadFileName("asset.dat");
        request.setDownloadMd5Verify(true);
        request.setDownloadFileNameDecode(false);
        request.setDownloadTempFile(true);
        request.setDownloadFileNameConflict(false);

        Request copy = request.buildRequest().newBuilder().build();
        assertEquals("single", copy.tag(NetTag.RequestId.class).getValue());
        assertEquals("group", copy.tag(NetTag.RequestGroup.class).getValue());
        assertEquals("key", copy.tag(NetTag.CacheKey.class).getValue());
        assertEquals(3000L, copy.tag(NetTag.CacheValidTime.class).getValue());
        assertEquals("folder", copy.tag(NetTag.DownloadFileDir.class).getValue());
        assertEquals("asset.dat", copy.tag(NetTag.DownloadFileName.class).getValue());
        assertTrue(copy.tag(NetTag.DownloadFileMD5Verify.class).getValue());
        assertFalse(copy.tag(NetTag.DownloadFileNameDecode.class).getValue());
        assertTrue(copy.tag(NetTag.DownloadTempFile.class).getValue());
        assertFalse(copy.tag(NetTag.DownloadFileConflictRename.class).getValue());
    }
}
