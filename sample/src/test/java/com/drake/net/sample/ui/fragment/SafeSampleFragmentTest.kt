package com.drake.net.sample.ui.fragment

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import com.drake.brv.PageRefreshLayout
import com.drake.brv.utils.models
import com.drake.net.NetConfig
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.request.uploadListeners
import com.drake.net.sample.R
import com.drake.net.sample.base.initializeSampleViews
import com.drake.net.sample.constants.Api
import com.drake.net.sample.converter.SerializationConverter
import com.drake.net.sample.mock.demoResponse
import com.drake.net.sample.mock.isDemo
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.modern.ModernDataBindingFragment
import com.drake.net.sample.modern.ModernRequestFragment
import com.drake.net.sample.modern.ModernViewBindingFragment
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Duration
import java.util.concurrent.CountDownLatch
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
    @Volatile private var bodyFor: (Request) -> String = { responseBody }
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
                    .code(responseCode).message("fixture").body(bodyFor(request).toResponseBody()).build()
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

    @Test fun homeCanSendRetryAndShowAnEmptyBodyWithoutOpeningTheMenu() {
        val root = show(SimpleRequestFragment())
        val picker = root.findViewById<Spinner>(R.id.methodPicker)
        val action = root.findViewById<View>(R.id.send)
        val status = root.findViewById<TextView>(R.id.responseStatus)
        val details = root.findViewById<TextView>(R.id.tvFragment)
        assertEquals(9, picker.count)
        assertEquals("GET", picker.selectedItem)
        assertTrue(requests.isEmpty())
        responseCode = 503
        assertTrue(action.performClick())
        assertFalse(action.isEnabled)
        assertFalse(picker.isEnabled)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.requestProgress).visibility)
        action.performClick()
        awaitUi { action.isEnabled }
        assertEquals("GET", requests.remove().method)
        assertTrue(requests.isEmpty())
        assertEquals(root.context.getString(R.string.request_retry), details.text.toString())
        assertTrue(status.text.contains("GET"))
        responseCode = 200
        responseBody = ""
        picker.setSelection((0 until picker.count).first { picker.getItemAtPosition(it) == "HEAD" })
        main.idle()
        action.performClick()
        awaitUi { action.isEnabled }
        assertEquals("HEAD", requests.remove().method)
        assertTrue(requests.isEmpty())
        assertEquals(root.context.getString(R.string.response_empty), details.text.toString())
        assertTrue(picker.isEnabled)
        assertTrue(status.text.contains("HEAD"))
        assertEquals(View.GONE, root.findViewById<View>(R.id.requestProgress).visibility)
    }

    @Test fun returningToHomeKeepsTheLastCompletedResultWithoutSendingAgain() {
        val screen = SimpleRequestFragment()
        val root = show(screen)
        root.findViewById<Spinner>(R.id.methodPicker).setSelection(1)
        main.idle()
        root.findViewById<View>(R.id.send).performClick()
        awaitUi { root.findViewById<TextView>(R.id.tvFragment).text.toString() == "fixture" }
        val previous = root.findViewById<TextView>(R.id.responseStatus).text.toString()
        assertEquals("POST", requests.remove().method)
        val manager = host.get().supportFragmentManager
        manager.beginTransaction().detach(screen).commitNow()
        manager.beginTransaction().attach(screen).commitNow()
        main.idle()
        val restored = screen.requireView()
        assertEquals(previous, restored.findViewById<TextView>(R.id.responseStatus).text.toString())
        assertEquals("fixture", restored.findViewById<TextView>(R.id.tvFragment).text.toString())
        assertEquals("POST", restored.findViewById<Spinner>(R.id.methodPicker).selectedItem)
        assertTrue(restored.findViewById<View>(R.id.send).isEnabled)
        assertTrue(requests.isEmpty())
    }

    @Test fun retryingAnAutomaticExampleDoesNotRequireNavigatingAway() {
        responseCode = 503
        val root = show(ParallelNetworkFragment())
        val again = root.findViewById<TextView>(R.id.requestAgain)
        val output = root.findViewById<TextView>(R.id.tvFragment)
        awaitUi { again.visibility == View.VISIBLE }
        assertEquals(root.context.getString(R.string.try_again), again.text.toString())
        assertTrue(output.text.contains("503"))
        responseCode = 200
        assertTrue(again.performClick())
        assertEquals(View.GONE, again.visibility)
        awaitUi { output.text.toString() == "fixture\n\nfixture\n\nfixture" }
        assertEquals(root.context.getString(R.string.run_again), again.text.toString())
        assertEquals(View.VISIBLE, again.visibility)
    }

    @Test fun racingRequestsCanFinishAndRestartAfterOtherCandidatesFail() {
        val arrived = CountDownLatch(4)
        bodyFor = {
            arrived.countDown()
            if (it.url.encodedPath != Api.TEXT) throw IOException("unavailable")
            arrived.await(4, TimeUnit.SECONDS)
            "winner"
        }
        val root = show(FastestFragment())
        val text = root.findViewById<TextView>(R.id.tvFragment)
        val again = root.findViewById<TextView>(R.id.requestAgain)
        awaitUi { text.text == "winner" && again.visibility == View.VISIBLE }
        assertEquals(setOf(Api.TEXT, Api.DELAY, "/api0", "/api1"), requests.map { it.url.encodedPath }.toSet())
        assertTrue(requests.all { it.url.isDemo() })
        assertTrue(again.performClick())
        awaitUi { text.text == "winner" && again.visibility == View.VISIBLE }
        assertEquals(2, requests.count { it.url.encodedPath == Api.TEXT })
    }

    @Test fun offlinePreviewsPreserveTheCacheAndRecoverOnRetry() {
        bodyFor = { if (it.cacheControl.onlyIfCached) "cached" else throw IOException("offline") }
        val root = show(PreviewCacheFragment())
        val text = root.findViewById<TextView>(R.id.tvFragment)
        val status = root.findViewById<TextView>(R.id.cacheStatus)
        val again = root.findViewById<TextView>(R.id.requestAgain)
        awaitUi { status.text == root.context.getString(R.string.preview_offline) }
        assertEquals("cached", text.text.toString())
        assertEquals(root.context.getString(R.string.try_again), again.text.toString())
        bodyFor = { if (it.cacheControl.onlyIfCached) "cached" else "fresh" }
        assertTrue(again.performClick())
        awaitUi { status.text == root.context.getString(R.string.preview_refreshed) }
        assertEquals("fresh", text.text.toString())
        assertEquals(listOf(true, false, true, false), requests.map { it.cacheControl.onlyIfCached })
    }

    @Test fun fallbackPageDisplaysTheCachedValueOnlyAfterNetworkFailure() {
        bodyFor = { if (it.cacheControl.onlyIfCached) "cached" else throw IOException("offline") }
        val root = show(ReadCacheFragment())
        awaitUi { root.findViewById<TextView>(R.id.tvFragment).text == "cached" }
        assertEquals(listOf(false, true), requests.map { it.cacheControl.onlyIfCached })
    }

    @Test fun cancellingTheLoadingDialogAllowsAnImmediateRetry() {
        val release = CountDownLatch(1)
        bodyFor = {
            release.await(5, TimeUnit.SECONDS)
            "old"
        }
        try {
            val root = show(AutoDialogFragment())
            val output = root.findViewById<TextView>(R.id.tvFragment)
            val again = root.findViewById<TextView>(R.id.requestAgain)
            awaitUi { requests.isNotEmpty() }
            ShadowDialog.getLatestDialog().cancel()
            awaitUi { again.visibility == View.VISIBLE }
            assertEquals(root.context.getString(R.string.cancelled), output.text.toString())
            bodyFor = { "new" }
            assertTrue(again.performClick())
            awaitUi { output.text == "new" }
            release.countDown()
            awaitUi { NetConfig.okHttpClient.dispatcher.runningCallsCount() == 0 }
            assertEquals("new", output.text.toString())
        } finally {
            release.countDown()
        }
    }

    @Test fun theDeadlineUnlocksTheButtonAndDoesNotPublishALateBody() {
        val release = CountDownLatch(1)
        bodyFor = {
            release.await(5, TimeUnit.SECONDS)
            "late"
        }
        try {
            val root = show(LimitedTimeFragment())
            val action = root.findViewById<View>(R.id.start)
            val result = root.findViewById<TextView>(R.id.tvResult)
            main.idleFor(Duration.ofMillis(50))
            assertTrue(action.performClick())
            awaitUi { requests.isNotEmpty() }
            assertFalse(action.isEnabled)
            main.idleFor(Duration.ofMillis(100))
            release.countDown()
            awaitUi { action.isEnabled && NetConfig.okHttpClient.dispatcher.runningCallsCount() == 0 }
            assertEquals(root.context.getString(R.string.limit_elapsed), result.text.toString())
        } finally {
            release.countDown()
        }
    }

    @Test fun timerCanPauseResetResumeAndFinishFromThePage() {
        val root = show(SuperIntervalFragment())
        val toggle = root.findViewById<TextView>(R.id.toggleTimer)
        val count = root.findViewById<TextView>(R.id.tvFragment)
        main.idleFor(Duration.ofSeconds(2))
        toggle.performClick()
        assertEquals(root.context.getString(R.string.interval_resume), toggle.text.toString())
        val paused = count.text
        main.idleFor(Duration.ofSeconds(2))
        assertEquals(paused, count.text)
        root.findViewById<View>(R.id.resetTimer).performClick()
        assertEquals("10", count.text)
        toggle.performClick()
        assertEquals(root.context.getString(R.string.interval_pause), toggle.text.toString())
        main.idleFor(Duration.ofSeconds(12))
        assertEquals(root.context.getString(R.string.timer_finished), count.text.toString())
        assertEquals(root.context.getString(R.string.interval_start), toggle.text.toString())
        assertTrue(requests.isEmpty())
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
        val status = root.findViewById<TextView>(R.id.dispatchResult)
        awaitUi { status.text == root.context.getString(R.string.dispatch_complete) }
        assertTrue(requests.isEmpty())
    }

    @Test fun asynchronousWorkShowsTheFinalValue() {
        val result = show(AsyncTaskFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { result.text == "结果" }
        assertTrue(requests.isEmpty())
    }

    @Test fun diagnosticPagesShowTheExpectedOutcome() {
        val example = show(InterceptorFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { example.text == "fixture" }
        assertEquals(Api.TEXT, requests.remove().url.encodedPath)
        responseCode = 404
        val error = show(ErrorHandlerFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { error.text.contains("404") }
        assertEquals(Api.HOST + "/error", requests.remove().url.toString())
        val trace = show(ExceptionTraceFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { trace.text == trace.context.getString(R.string.trace_result) }
        assertEquals(Api.HOST + "/trace-missing", requests.remove().url.toString())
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

    @Test fun largeCertificateResponseCanBeReadWithoutRepeatingTheRequest() {
        val prefix = "a".repeat(2047)
        responseBody = prefix + "🌏" + "b".repeat(12000)
        val root = show(HttpsCertificateFragment())
        val button = root.findViewById<View>(R.id.btn_trust_certificate)
        val other = root.findViewById<View>(R.id.btn_import_certificate)
        val text = root.findViewById<TextView>(R.id.tvResponse)
        val toggle = root.findViewById<TextView>(R.id.toggleResponse)
        button.performClick()
        assertFalse(button.isEnabled || other.isEnabled)
        button.performClick()
        awaitUi { toggle.visibility == View.VISIBLE && button.isEnabled && other.isEnabled }
        assertEquals(prefix + "…", text.text.toString())
        toggle.performClick()
        assertEquals(responseBody, text.text.toString())
        toggle.performClick()
        assertEquals(prefix + "…", text.text.toString())
        assertEquals(1, requests.size)
        responseBody = "short"
        button.performClick()
        awaitUi { button.isEnabled && text.text.toString() == "short" }
        assertEquals(View.GONE, toggle.visibility)
        assertEquals(2, requests.size)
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

    @Test fun exampleSearchDebouncesIgnoresDuplicatesAndClearsResults() {
        initializeSampleViews()
        NetConfig.converter = SerializationConverter()
        bodyFor = { host.get().demoResponse(it.url, it.method).text }
        val root = show(EditDebounceFragment())
        val input = root.findViewById<EditText>(R.id.etInput)
        val results = root.findViewById<RecyclerView>(R.id.rv)
        val page = root.findViewById<View>(R.id.page)
        val status = root.findViewById<TextView>(R.id.searchStatus)
        assertEquals(View.GONE, page.visibility)
        input.setText("Jett")
        main.idleFor(Duration.ofMillis(130))
        input.setText(" hAdEs ")
        main.idleFor(Duration.ofMillis(250))
        assertTrue(requests.isEmpty())
        main.idleFor(Duration.ofMillis(100))
        awaitUi { results.models?.size == 1 }
        assertEquals("Hades", (results.models?.single() as GameModel.Data).name)
        assertEquals(root.context.getString(R.string.search_count, 1), status.text)
        val query = requests.remove().url
        assertEquals("hAdEs", query.queryParameter("search"))
        assertEquals("1", query.queryParameter("page"))
        input.setText("hAdEs")
        main.idleFor(Duration.ofSeconds(1))
        assertTrue(requests.isEmpty())
        input.setText(" ")
        assertEquals(View.GONE, page.visibility)
        assertTrue(results.models.isNullOrEmpty())
        main.idleFor(Duration.ofSeconds(1))
        assertTrue(requests.isEmpty())
        input.setText("未收录")
        input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        awaitUi { status.text == root.context.getString(R.string.search_count, 0) }
        assertTrue(results.models.isNullOrEmpty())
        assertEquals(View.VISIBLE, page.visibility)
        assertNotNull(page.findViewById<View>(R.id.retry))
        assertEquals("未收录", requests.remove().url.queryParameter("search"))
        main.idleFor(Duration.ofSeconds(1))
        assertTrue(requests.isEmpty())
    }

    @Test fun changingSearchWhileLoadingCannotPublishThePreviousResponse() {
        initializeSampleViews()
        NetConfig.converter = SerializationConverter()
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        bodyFor = {
            if (it.url.queryParameter("search") == "Jett") {
                try {
                    release.await(5, TimeUnit.SECONDS)
                } finally {
                    finished.countDown()
                }
            }
            host.get().demoResponse(it.url, it.method).text
        }
        val root = show(EditDebounceFragment())
        val input = root.findViewById<EditText>(R.id.etInput)
        val results = root.findViewById<RecyclerView>(R.id.rv)
        try {
            input.setText("Jett")
            main.idleFor(Duration.ofMillis(350))
            awaitUi { requests.size == 1 }
            input.setText("双人")
            input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
            awaitUi { results.models?.size == 1 }
            assertEquals(12, (results.models?.single() as GameModel.Data).id)
        } finally {
            release.countDown()
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        awaitUi { NetConfig.okHttpClient.dispatcher.runningCallsCount() == 0 }
        assertEquals(listOf("Jett", "双人"), requests.map { it.url.queryParameter("search") })
        assertEquals(12, (results.models?.single() as GameModel.Data).id)
    }

    @Test fun pagingVisitsEachLocalRecordOnceAndRefreshResetsTheIndex() {
        initializeSampleViews()
        NetConfig.converter = SerializationConverter()
        bodyFor = { host.get().demoResponse(it.url, it.method).text }
        val root = show(PullRefreshFragment())
        val page = root.findViewById<PageRefreshLayout>(R.id.page)
        val results = root.findViewById<RecyclerView>(R.id.rv)
        awaitUi { results.models?.size == 5 }
        for (size in listOf(10, 12)) {
            page.onLoadMore(page)
            awaitUi { results.models?.size == size }
        }
        assertEquals((1..12).toList(), results.models?.map { (it as GameModel.Data).id })
        page.onRefresh(page)
        awaitUi { results.models?.size == 5 }
        assertEquals(listOf("1", "2", "3", "1"), requests.map { it.url.queryParameter("page") })
    }

    @Test fun theRefreshOnlyExampleReplacesItsListInsteadOfAppending() {
        initializeSampleViews()
        NetConfig.converter = SerializationConverter()
        bodyFor = { host.get().demoResponse(it.url, it.method).text }
        val root = show(PushRefreshFragment())
        val page = root.findViewById<PageRefreshLayout>(R.id.page)
        val results = root.findViewById<RecyclerView>(R.id.rv)
        awaitUi { results.models?.size == 12 }
        val initial = results.models
        page.onRefresh(page)
        awaitUi { results.models !== initial && results.models?.size == 12 }
        assertEquals((1..12).toList(), results.models?.map { (it as GameModel.Data).id })
        assertEquals(listOf(Api.GAME, Api.GAME), requests.map { it.url.encodedPath })
    }

    @Test fun visibleRetryReplacesTheErrorPageWithTheResponse() {
        initializeSampleViews()
        responseCode = 503
        val root = show(StateLayoutFragment())
        awaitUi { root.findViewById<View>(R.id.retry) != null }
        responseCode = 200
        assertTrue(root.findViewById<View>(R.id.retry).performClick())
        val result = root.findViewById<TextView>(R.id.tvFragment)
        awaitUi { result.text == "fixture" }
        assertEquals(listOf(Api.TEXT, Api.TEXT), requests.map { it.url.encodedPath })
    }

    @Test fun transferFailureUnlocksTheActionsAndASecondUploadCanSucceed() {
        responseCode = 503
        val root = show(UploadFileFragment())
        val action = root.findViewById<View>(R.id.btnFile)
        val gallery = root.findViewById<View>(R.id.btnUri)
        val status = root.findViewById<TextView>(R.id.transferStatus)
        assertTrue(action.performClick())
        assertFalse(action.isEnabled)
        assertFalse(gallery.isEnabled)
        action.performClick()
        awaitUi { status.text == root.context.getString(R.string.upload_failed) }
        assertEquals(1, requests.size)
        assertTrue(action.isEnabled && gallery.isEnabled)
        responseCode = 200
        action.performClick()
        awaitUi { status.text == root.context.getString(R.string.transfer_upload_done) }
        assertEquals(100, root.findViewById<SeekBar>(R.id.seek).progress)
        assertEquals(2, requests.size)
    }

    @Test fun cancellingAndRestartingDownloadRejectsLateUpdates() {
        val release = CountDownLatch(1)
        bodyFor = {
            if (requests.size == 1) release.await(5, TimeUnit.SECONDS)
            "fixture"
        }
        val root = show(DownloadFileFragment())
        val action = root.findViewById<TextView>(R.id.downloadAction)
        val status = root.findViewById<TextView>(R.id.transferStatus)
        try {
            awaitUi { requests.size == 1 }
            action.performClick()
            assertEquals(root.context.getString(R.string.transfer_cancelled), status.text)
            assertEquals(root.context.getString(R.string.download_again), action.text.toString())
            action.performClick()
            awaitUi { status.text == root.context.getString(R.string.transfer_download_done) }
        } finally {
            release.countDown()
        }
        awaitUi { NetConfig.okHttpClient.dispatcher.runningCallsCount() == 0 }
        assertEquals(root.context.getString(R.string.transfer_download_done), status.text)
        assertEquals(2, requests.size)
    }

    @Test fun parallelAndCallbackExamplesActuallyShowTheResponse() {
        bodyFor = { it.method }
        val parallel = show(ParallelNetworkFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { parallel.text.toString() == "GET\n\nPOST\n\nTRACE" }
        val result = show(CallbackRequestFragment()).findViewById<TextView>(R.id.tvFragment)
        awaitUi { result.text.toString() == "POST" }
        assertEquals(4, requests.size)
    }

    @Test fun bothViewBindingStylesKeepTheActionsAndResultConnected() {
        for (fragment in listOf(ModernDataBindingFragment(), ModernViewBindingFragment())) {
            val root = show(fragment)
            main.idleFor(Duration.ofMillis(50))
            assertTrue(root.findViewById<View>(R.id.btnSuccess).performClick())
            val status = root.findViewById<TextView>(R.id.tvState)
            awaitUi {
                main.idleFor(Duration.ofMillis(17))
                status.text.toString() == "成功：fixture"
            }
            assertEquals("SUCCESS", requests.remove().url.queryParameter("scenario"))
            assertEquals(View.GONE, root.findViewById<View>(R.id.progress).visibility)
            host.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        }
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
