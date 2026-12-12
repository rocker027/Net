package example.custom;

import com.drake.net.Net;
import com.drake.net.diagnostics.NetEventListener;
import com.drake.net.request.UrlRequest;

final class JavaConsumer {
    static String read(String path, NetEventListener listener) {
        UrlRequest request = Net.get(path);
        request.setDiagnostics(listener);
        request.setMaxResponseBodyBytes(1024L);
        return request.execute(String.class);
    }
}
