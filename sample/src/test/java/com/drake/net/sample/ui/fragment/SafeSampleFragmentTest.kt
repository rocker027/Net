package com.drake.net.sample.ui.fragment

import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.drake.net.NetConfig
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.modern.ModernRequestFragment
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class SafeSampleFragmentTest {
    private val originalHost = NetConfig.host
    private val originalClient = NetConfig.okHttpClient
    private val requests = LinkedBlockingQueue<Request>()
    private val host = Robolectric.buildActivity(FragmentActivity::class.java)
    private val main = shadowOf(Looper.getMainLooper())

    @Before fun setUp() {
        NetConfig.host = Api.HOST
        // 終止於應用攔截器。即使示例目的地是外部網站，也不做 DNS 或網路存取。
        NetConfig.okHttpClient = OkHttpClient.Builder().toNetOkhttp()
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> = error("Unexpected network access")
            })
            .addInterceptor { chain ->
                val request = chain.request()
                requests.add(request)
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body("fixture".toResponseBody()).build()
            }.build()
        host.get().setTheme(R.style.AppTheme)
        host.setup()
    }

    @After fun tearDown() {
        host.pause().stop().destroy()
        main.idle()
        NetConfig.host = originalHost
        NetConfig.okHttpClient = originalClient
    }

    private fun show(fragment: Fragment): View {
        host.get().supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        main.idle()
        return fragment.requireView()
    }

    @Test fun timerUsesOnlyTheLocalPathAndStopsWhenCancelled() {
        val fragment = TimingRequestFragment()
        val root = show(fragment)
        for (button in listOf(R.id.btnRepeat, R.id.infinityRepeat)) {
            fragment.onClick(root.findViewById(button))
            main.idleFor(Duration.ofSeconds(1))
            val request = requireNotNull(requests.poll(5, TimeUnit.SECONDS))
            assertEquals(Api.HOST + Api.TIME, request.url.toString())
            assertNull(request.header("token"))
            fragment.onClick(root.findViewById(R.id.btnCancel))
            main.idleFor(Duration.ofSeconds(5))
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun certificateExampleUsesConfiguredClientAndHttps() {
        val root = show(HttpsCertificateFragment())
        val button = root.findViewById<TextView>(R.id.btn_trust_certificate)
        assertEquals("使用系统信任证书", button.text.toString())
        assertTrue(button.performClick())
        main.idle()
        val request = requireNotNull(requests.poll(5, TimeUnit.SECONDS))
        assertTrue(request.url.isHttps)
        assertNull(request.header("token"))
    }

    @Test fun missingPrivateCaDoesNotFallBackToAnUnverifiedRequest() {
        val root = show(HttpsCertificateFragment())
        val text = root.findViewById<TextView>(R.id.tvResponse)
        assertTrue(root.findViewById<View>(R.id.btn_import_certificate).performClick())
        // 檔案在 IO 執行緒讀取，等候主執行緒收到失敗提示。
        repeat(250) {
            main.idle()
            assertTrue(requests.isEmpty())
            if (text.text.contains("https.certificate")) return
            Thread.sleep(10)
        }
        fail("Expected missing certificate guidance")
    }

    @Test fun modernDemoDisposesCompositionWithTheView() {
        val fragment = ModernRequestFragment()
        val view = show(fragment) as ComposeView
        assertTrue(view.hasComposition)
        host.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        main.idle()
        assertFalse(view.hasComposition)
        assertTrue(requests.isEmpty())
    }
}
