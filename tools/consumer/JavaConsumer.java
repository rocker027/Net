package example.custom;

import com.drake.net.Net;
import com.drake.net.diagnostics.NetEventListener;
import com.drake.net.okhttp.OriginHeaderKt;
import com.drake.net.request.UrlRequest;
import com.drake.net.tag.NetTag;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

final class JavaConsumer {
    static boolean removeNull(NetTag.UploadListeners listeners) {
        return listeners.remove(null);
    }

    static String read(String path, NetEventListener listener) {
        UrlRequest request = Net.get(path);
        request.setDiagnostics(listener);
        request.setMaxResponseBodyBytes(1024L);
        return request.execute(String.class);
    }

    static OkHttpClient originClient(HttpUrl origin) {
        return OriginHeaderKt.addOriginHeader(
                new OkHttpClient.Builder(), "Authorization", new HttpUrl[]{origin}, request -> "value").build();
    }
}
