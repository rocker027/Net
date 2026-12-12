package com.drake.net.sample.modern

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.drake.net.NetConfig
import com.drake.net.error.NetErrorDispatcher
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.mock.installDemoTransport
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class ModernScenarioTest {
    private val originalHost = NetConfig.host
    private val originalClient = NetConfig.okHttpClient
    private val originalErrors = NetConfig.errorDispatcher
    private val host = Robolectric.buildActivity(FragmentActivity::class.java)
    private val main = shadowOf(Looper.getMainLooper())
    private val builder = OkHttpClient.Builder().toNetOkhttp()
    private val transport = builder.installDemoTransport(RuntimeEnvironment.getApplication())

    @Before fun setup() {
        NetConfig.host = Api.HOST
        NetConfig.errorDispatcher = NetErrorDispatcher()
        NetConfig.okHttpClient = builder.build()
        host.get().setTheme(R.style.AppTheme)
        host.setup()
    }

    @After fun tearDown() {
        try {
            host.pause().stop().destroy()
            main.idle()
            transport.close()
            NetConfig.okHttpClient.connectionPool.evictAll()
        } finally {
            NetConfig.host = originalHost
            NetConfig.okHttpClient = originalClient
            NetConfig.errorDispatcher = originalErrors
        }
    }

    private fun show(fragment: Fragment): View {
        host.get().supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        main.idleFor(Duration.ofMillis(32))
        return fragment.requireView()
    }

    private fun awaitFrame(expected: String, present: () -> Boolean) {
        val start = System.nanoTime()
        do {
            main.idleFor(Duration.ofMillis(32))
            if (present()) return
            Thread.sleep(5)
        } while (System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5))
        fail("未顯示 $expected")
    }

    private fun SemanticsNode.nodes(): List<SemanticsNode> = listOf(this) + children.flatMap { it.nodes() }

    @Test fun composeButtonsDriveSizeErrorsSharedReadsAndRetryRecovery() {
        val view = show(ModernRequestFragment()) as ComposeView
        val root = view.getChildAt(0) as ViewRootForTest
        fun find(text: String) = root.semanticsOwner.rootSemanticsNode.nodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        }
        fun click(text: String) {
            val node = requireNotNull(find(text)) { "找不到 $text" }
            assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        }
        click("读取 5 字节，单次上限 4 字节")
        awaitFrame("超限") { find("失败：响应超过 4 字节上限") != null }
        click("合并 10 个同时读取的 GET")
        awaitFrame("合併") { find("成功：10 位读者，1 次请求，本机 API 请求成功") != null }
        click("MVI")
        awaitFrame("MVI 初始狀態") { find("等待请求") != null }
        click("503 要求稍后再试，停止重试")
        awaitFrame("停止重試") { find("失败：503") != null }
        click("慢速 503，整笔请求限时 650 毫秒")
        awaitFrame("總逾時") { find("失败：TIMEOUT") != null }
        click("前两次 503，第三次成功")
        awaitFrame("重試成功") { find("成功：第 3 次请求成功") != null }
    }

    private fun View.textView(text: String): TextView? {
        if (this is TextView && this.text.toString() == text) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).textView(text)?.let { return it }
        return null
    }

    private fun bindingScenario(fragment: Fragment) {
        val view = show(fragment)
        assertTrue(requireNotNull(view.textView("HTTP 503（全域错误提示）")).performClick())
        awaitFrame("HTTP 503") { view.textView("失败：503") != null }
        assertTrue(requireNotNull(view.textView("请求成功")).performClick())
        awaitFrame("重試後成功") { view.textView("成功：本机 API 请求成功") != null }
    }

    @Test fun viewBindingReflectsLocalFailureAndRecovery() = bindingScenario(ModernViewBindingFragment())

    @Test fun dataBindingReflectsLocalFailureAndRecovery() = bindingScenario(ModernDataBindingFragment())
}
