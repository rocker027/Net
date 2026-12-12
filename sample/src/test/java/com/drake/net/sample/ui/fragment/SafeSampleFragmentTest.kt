package com.drake.net.sample.ui.fragment

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.Window
import android.widget.PopupMenu
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.drake.net.NetConfig
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.request.uploadListeners
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.converter.SerializationConverter
import com.drake.net.sample.modern.ModernRequestFragment
import com.drake.net.sample.ui.fragment.converter.FastJsonConvertFragment
import com.drake.net.sample.ui.fragment.converter.GsonConvertFragment
import com.drake.net.sample.ui.fragment.converter.MoshiConvertFragment
import com.drake.net.sample.ui.fragment.converter.SerializationConvertFragment
import com.drake.net.sample.vm.UserViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class SafeSampleFragmentTest {
    private val originalHost = NetConfig.host
    private val originalClient = NetConfig.okHttpClient
    private val originalConverter = NetConfig.converter
    private val requests = LinkedBlockingQueue<Request>()
    @Volatile private var responseCode = 200
    @Volatile private var responseBody = "fixture"
    private val host = Robolectric.buildActivity(FragmentActivity::class.java)
    private val main = shadowOf(Looper.getMainLooper())

    @Before fun setUp() {
        NetConfig.host = Api.HOST
        NetConfig.app = host.get().application
        // 終止於應用攔截器。即使示例目的地是外部網站，也不做 DNS 或網路存取。
        NetConfig.okHttpClient = OkHttpClient.Builder().toNetOkhttp()
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> = error("Unexpected network access")
            })
            .addInterceptor { chain ->
                val request = chain.request()
                requests.add(request)
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(responseCode).message("fixture").body(responseBody.toResponseBody()).build()
            }.build()
        host.get().setTheme(R.style.AppTheme)
        host.setup()
    }

    @After fun tearDown() {
        host.pause().stop().destroy()
        main.idle()
        NetConfig.host = originalHost
        NetConfig.okHttpClient = originalClient
        NetConfig.converter = originalConverter
    }

    private fun show(fragment: Fragment): View {
        host.get().supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        main.idle()
        return fragment.requireView()
    }

    private fun awaitUi(condition: () -> Boolean) {
        repeat(500) {
            main.idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("The intercepted request did not reach the UI")
    }

    private fun menu() = PopupMenu(host.get(), host.get().window.decorView).menu.also {
        host.get().onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, it)
    }

    @Test fun requestMenuHandlesEachMethodOnceAndLeavesUnrelatedActionsAlone() {
        val root = show(SimpleRequestFragment())
        val text = root.findViewById<TextView>(R.id.tvFragment)
        val options = menu()
        for (i in 0 until options.size()) {
            val option = options.getItem(i)
            val label = option.title.toString()
            responseBody = label
            assertTrue(label, host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, option))
            awaitUi { text.text.toString() == label }
            val request = requests.remove()
            assertEquals(if (label == "JSON") "POST" else label, request.method)
            assertEquals(Api.TEXT, request.url.encodedPath)
            if (label == "JSON") assertEquals("json", request.body?.contentType()?.subtype)
            assertTrue(requests.isEmpty())
        }
        assertFalse(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.add("unknown")))
    }

    @Test fun converterScreensReadTheSameGameAssetAndReleaseTheirMenus() {
        responseBody = host.get().resources.openRawResource(R.raw.game).bufferedReader().use { it.readText() }
        val manager = host.get().supportFragmentManager
        for (fragment in listOf(FastJsonConvertFragment(), GsonConvertFragment(), MoshiConvertFragment(),
            SerializationConvertFragment())) {
            val root = show(fragment)
            val result = root.findViewById<TextView>(R.id.tvFragment)
            awaitUi { result.text.toString() == "Jett: The Far Shore" }
            assertEquals(Api.GAME, requests.remove().url.encodedPath)
            assertTrue(root.findViewById<TextView>(R.id.tvConvertTip).text.lines().size >= 2)
            assertEquals(4, menu().size())
            manager.beginTransaction().remove(fragment).commitNow()
            assertEquals(0, menu().size())
        }
    }

    @Test fun intervalMenuControlsOnlyTheCurrentScreen() {
        val fragment = SuperIntervalFragment()
        val label = show(fragment).findViewById<TextView>(R.id.tvFragment)
        val options = menu()
        assertEquals(7, options.size())
        for (action in listOf(R.id.pause, R.id.resume, R.id.reset, R.id.switch_interval, R.id.start, R.id.stop)) {
            assertTrue(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.findItem(action)))
            main.idle()
        }
        assertEquals("计时完成", label.text)
        assertTrue(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.findItem(R.id.cancel)))
        assertFalse(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.add("unknown")))
        host.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        assertEquals(0, menu().size())
        assertTrue(requests.isEmpty())
    }

    @Test fun uniqueRequestAndCoroutineSamplesKeepTheirWaitingAndCompletionLabels() {
        val unique = show(UniqueRequestFragment())
        val label = unique.findViewById<TextView>(R.id.tvResult)
        unique.findViewById<View>(R.id.btnRequest).performClick()
        assertEquals("请求中", label.text)
        awaitUi { label.text.toString() == "fixture" }
        assertEquals(Api.TEXT, requests.remove().url.encodedPath)
        val delayed = show(CoroutineScopeFragment()).findViewById<TextView>(R.id.tvFragment)
        assertEquals("等待2秒", delayed.text)
        main.idleFor(Duration.ofSeconds(2))
        assertEquals("任务结束", delayed.text)
    }

    @Test fun userInfoOnlyPublishesSuccessfulStringResults() {
        val model = UserViewModel()
        val values = mutableListOf<String?>()
        model.userInfo.observe(host.get()) { values.add(it) }
        model.fetchUserInfo()
        awaitUi { values.isNotEmpty() }
        assertEquals(Api.GAME, requests.remove().url.encodedPath)
        assertEquals(listOf("fixture"), values)
        responseCode = 503
        var error: Throwable? = null
        model.fetchUserInfo().catch { error = it }
        awaitUi { error != null }
        assertEquals(Api.GAME, requests.remove().url.encodedPath)
        assertEquals(listOf("fixture"), values)
    }

    @Test fun listAndProcessedDataFetchesKeepTheirIndependentResults() = runBlocking {
        val model = UserViewModel()
        withTimeout(5_000) {
            val list = model.fetchList(this)
            assertEquals("fixture处理数据", model.fetchPrecessData())
            assertEquals("fixture", list.await())
        }
        assertEquals(listOf(Api.TEXT, Api.TEXT), requests.map { it.url.encodedPath })
    }

    @Test fun userInfoBindingFollowsTheViewAndPreservesTheTwoInitialRequests() {
        NetConfig.converter = SerializationConverter()
        responseBody = "{}"
        val fragment = ViewModelRequestFragment()
        val view = show(fragment)
        awaitUi { requests.size == 2 }
        assertEquals(setOf(Api.CONFIG, Api.USER_INFO), requests.map { it.url.encodedPath }.toSet())
        val result = view.findViewById<TextView>(R.id.tvResponse)
        view.findViewById<View>(R.id.btnFetchUserinfo).performClick()
        awaitUi {
            main.idleFor(Duration.ofMillis(17))
            result.text.toString() == "{}"
        }
        assertEquals(Api.GAME, requests.last().url.encodedPath)
        host.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        assertNull(fragment.view)
    }

    @Test fun downloadActionUsesItsOwnMenuAndLocalFixtureOnly() {
        val fragment = DownloadFileFragment()
        val root = show(fragment)
        val output = File(root.context.filesDir, "net.apk")
        awaitUi { output.isFile && output.readText() == "fixture" }
        val options = menu()
        assertEquals(1, options.size())
        assertTrue(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.findItem(R.id.cancel)))
        assertFalse(host.get().onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, options.add("unknown")))
        assertEquals(1, requests.size)
        assertEquals("GET", requests.remove().method)
        host.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        assertEquals(0, menu().size())
    }

    @Test fun choosingALocalImageQueuesOneMultipartUpload() {
        val root = show(UploadFileFragment())
        val file = File(root.context.cacheDir, "fixture.jpg").apply { writeText("data") }
        root.findViewById<View>(R.id.btnUri).performClick()
        val activity = shadowOf(host.get())
        val picker = activity.nextStartedActivityForResult
        assertEquals(Intent.ACTION_PICK, picker.intent.action)
        activity.receiveResult(picker.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        awaitUi { requests.isNotEmpty() }
        val upload = requests.remove()
        assertEquals(Api.UPLOAD, upload.url.encodedPath)
        assertEquals("POST", upload.method)
        assertEquals("multipart", upload.body?.contentType()?.type)
        assertTrue(requests.isEmpty())
    }

    @Test fun cancelledPickerShowsFeedbackWithoutUploadingAndFileButtonStillWorks() {
        val root = show(UploadFileFragment())
        root.findViewById<View>(R.id.btnUri).performClick()
        val activity = shadowOf(host.get())
        val picker = activity.nextStartedActivityForResult
        activity.receiveResult(picker.intent, Activity.RESULT_CANCELED, Intent())
        main.idle()
        assertEquals("取消图片选择", ShadowToast.getTextOfLatestToast())
        assertTrue(requests.isEmpty())

        // 只在 Robolectric 沙箱建立稀疏檔，攔截器不傳輸檔案內容。
        val file = File(root.context.filesDir, "uploadFile.apk")
        RandomAccessFile(file, "rw").use { it.setLength(30L * 1024 * 1024) }
        root.findViewById<View>(R.id.btnFile).performClick()
        awaitUi { requests.isNotEmpty() }
        val upload = requests.remove()
        assertEquals(Api.UPLOAD, upload.url.encodedPath)
        val body = requireNotNull(upload.body)
        assertEquals("multipart", body.contentType()?.type)
        assertTrue(body.contentLength() > file.length())
        assertEquals(1, upload.uploadListeners().size)
        assertTrue(requests.isEmpty())
    }

    @Test fun dispatcherExampleLeavesTheSourceHintVisible() {
        val root = show(SwitchDispatcherFragment())
        assertEquals("查看Demo源码", root.findViewById<TextView>(R.id.tvFragment).text)
        assertTrue(requests.isEmpty())
    }

    @Test fun synchronousSampleDisplaysBothSuccessAndHttpErrorsOnTheMainThread() {
        val result = show(SyncRequestFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { result.text == "fixture" }
        assertEquals("POST", requests.remove().method)
        responseCode = 503
        val failure = show(SyncRequestFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { failure.text.startsWith("请求错误 = ") }
        assertEquals(Api.TEXT, requests.remove().url.encodedPath)
        assertEquals("fixture", result.text)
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
