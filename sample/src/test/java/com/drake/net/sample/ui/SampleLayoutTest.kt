package com.drake.net.sample.ui

import android.app.Application
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.navigation.fragment.NavHostFragment
import androidx.recyclerview.widget.RecyclerView
import com.drake.net.NetConfig
import com.drake.net.component.Progress
import com.drake.net.sample.R
import com.drake.net.sample.databinding.ActivityMainBinding
import com.drake.net.sample.databinding.FragmentEditDebounceBinding
import com.drake.net.sample.databinding.ItemGameBinding
import com.drake.net.sample.databinding.ItemPullListBinding
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.ui.activity.bindDrawerBackPress
import com.drake.net.sample.ui.activity.bindExampleFilter
import com.drake.net.sample.databinding.LayoutDrawerNavHeaderBinding
import com.drake.net.sample.ui.fragment.SimpleRequestFragment
import com.drake.net.sample.ui.fragment.transferProgress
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

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class SampleLayoutTest {
    private val controller = Robolectric.buildActivity(FragmentActivity::class.java)
    private val activity = controller.get()
    private val inflater get() = activity.layoutInflater

    @Before fun setUp() {
        activity.setTheme(R.style.AppTheme)
        controller.setup()
    }

    @After fun tearDown() {
        controller.pause().stop().destroy()
    }

    @Test fun navigationKeepsItsInitialDestinationAndDrawerTitle() {
        val binding = ActivityMainBinding.inflate(inflater)
        activity.setContentView(binding.root)
        assertTrue(activity.findViewById<View>(R.id.nav) is FragmentContainerView)
        val host = activity.supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment
        val destination = requireNotNull(host.navController.currentDestination)
        assertEquals(R.id.simple_request, destination.id)
        assertEquals("简单请求", binding.drawerNav.menu.findItem(destination.id).title)
        assertEquals("简单请求", destination.label)
    }

    @Test fun drawerFiltersWithoutRemovingRoutesAndRecoversFromNoMatches() {
        val layout = ActivityMainBinding.inflate(inflater)
        activity.setContentView(layout.root)
        val nav = layout.drawerNav
        val header = LayoutDrawerNavHeaderBinding.bind(nav.getHeaderView(0))
        header.findExample.setText("  CoMpoSe ")
        nav.bindExampleFilter(layout.drawer)
        val host = activity.supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment
        val entries = List(nav.menu.size()) { nav.menu.getItem(it) }
        val ids = entries.map { it.itemId }
        assertEquals(30, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(host.navController.graph.map { it.id }.toSet(), ids.toSet())
        entries.forEach { assertNotNull(it.title.toString(), host.navController.graph.findNode(it.itemId)) }
        assertEquals(listOf(R.id.modern_compose), entries.filter { it.isVisible }.map { it.itemId })
        header.findExample.setText("不存在的示例")
        assertTrue(entries.none { it.isVisible })
        assertEquals(View.VISIBLE, header.noExample.visibility)
        header.findExample.setText("")
        assertTrue(entries.all { it.isVisible })
        assertEquals(View.GONE, header.noExample.visibility)
        assertEquals(R.id.simple_request, host.navController.currentDestination?.id)
    }

    @Test fun homeShortcutsOpenExamplesAndBackReturnsToRequest() {
        val layout = ActivityMainBinding.inflate(inflater)
        activity.setContentView(layout.root)
        val host = activity.supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        for ((button, destination) in listOf(R.id.openUpload to R.id.upload_file, R.id.openScenarios to R.id.modern_compose)) {
            assertTrue(layout.nav.findViewById<View>(button).performClick())
            main.idle()
            assertEquals(destination, host.navController.currentDestination?.id)
            activity.onBackPressedDispatcher.onBackPressed()
            main.idle()
            assertEquals(R.id.simple_request, host.navController.currentDestination?.id)
        }
    }

    @Test fun backClosesAnOpenDrawerThenFallsThroughToNavigation() {
        val binding = ActivityMainBinding.inflate(inflater)
        activity.setContentView(binding.root)
        val drawer = binding.drawer
        var delegated = 0
        val dispatcher = activity.onBackPressedDispatcher
        dispatcher.addCallback(activity) { delegated++ }
        activity.bindDrawerBackPress(drawer)
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        drawer.openDrawer(GravityCompat.START, false)
        assertTrue(drawer.isDrawerOpen(GravityCompat.START))
        dispatcher.onBackPressed()
        assertEquals(0, delegated)
        // Robolectric 不會在每一幀自動呼叫 View.computeScroll。
        main.idleFor(Duration.ofSeconds(1))
        drawer.computeScroll()
        main.idle()
        assertFalse(drawer.isDrawerOpen(GravityCompat.START))
        dispatcher.onBackPressed()
        assertEquals(1, delegated)
    }

    @Test fun requestMenuExistsOnlyOnceAndOnlyForTheActiveView() {
        val fragment = SimpleRequestFragment()
        val manager = activity.supportFragmentManager
        fun menu() = PopupMenu(activity, activity.window.decorView).menu.also {
            activity.onCreatePanelMenu(0, it)
        }
        manager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        assertEquals("GET", menu().findItem(R.id.get).title)
        assertEquals(9, menu().size())
        controller.pause()
        assertEquals(0, menu().size())
        controller.resume()
        assertEquals(9, menu().size())
        manager.beginTransaction().detach(fragment).commitNow()
        assertEquals(0, menu().size())
        manager.beginTransaction().attach(fragment).commitNow()
        assertEquals(9, menu().size())
        manager.beginTransaction().remove(fragment).commitNow()
        assertEquals(0, menu().size())
    }

    @Test fun drawerRestoredBeforeFirstLayoutStillConsumesBack() {
        val binding = ActivityMainBinding.inflate(inflater)
        val drawer = binding.drawer
        var delegated = false
        val dispatcher = activity.onBackPressedDispatcher
        dispatcher.addCallback(activity) { delegated = true }
        activity.bindDrawerBackPress(drawer)
        drawer.openDrawer(GravityCompat.START, false)
        activity.setContentView(binding.root)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(drawer.isDrawerOpen(GravityCompat.START))
        dispatcher.onBackPressed()
        assertFalse(delegated)
    }

    @Test fun transferLabelsKeepThePercentSpacingAndEachFieldInOrder() {
        for ((format, action) in listOf(R.string.progress_download to "下载", R.string.progress_upload to "上传")) {
            val actual = activity.getString(format, 37, "A", "B", "C", "D", "E", "F")
            assertEquals(
                "${action}进度: 37% ${action}速度: A     \n\n文件大小: B  已${action}: C  剩余大小: D" +
                    "\n\n已使用时间: E  剩余时间: F", actual
            )
        }
        assertEquals(6, activity.getString(R.string.tip_serialization).lines().size)
        assertEquals(2, activity.getString(R.string.tip_fast_json).lines().size)
    }

    @Test fun progressUpdatesAreDiscardedWhenTheViewIsDestroyed() {
        NetConfig.app = activity.application
        val fragment = Fragment(R.layout.fragment_download_file)
        val manager = activity.supportFragmentManager
        manager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        val details = fragment.requireView().findViewById<TextView>(R.id.tvProgress)
        val seek = fragment.requireView().findViewById<SeekBar>(R.id.seek)
        val listener = fragment.viewLifecycleOwner.transferProgress(seek, details, R.string.progress_download)
        val progress = Progress()
        listener.onProgress(progress)
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        assertEquals(progress.progress(), seek.progress)
        assertTrue(details.text.startsWith("下载进度: "))
        manager.beginTransaction().remove(fragment).commitNow()
        val previous = details.text
        main.idleFor(Duration.ofSeconds(3))
        listener.onProgress(progress)
        main.idle()
        assertEquals(previous, details.text)
    }

    @Test fun decorativeImagesHaveAdjacentLabelsAndAreNotReadTwice() {
        for ((layout, label, text) in listOf(
            Triple(R.layout.layout_empty, R.id.msg, "暂无数据"),
            Triple(R.layout.layout_error, R.id.msg, "网络异常"),
            Triple(R.layout.layout_drawer_nav_header, R.id.tvName, "刘强东")
        )) {
            val root = inflater.inflate(layout, FrameLayout(activity), false)
            val image = root.findViewById<View>(R.id.iv)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, image.importantForAccessibility)
            assertNull(image.contentDescription)
            assertEquals(text, root.findViewById<TextView>(label).text.toString())
        }
    }

    @Test fun searchIsTextInputWithoutAutofill() {
        val input = FragmentEditDebounceBinding.inflate(inflater).etInput
        assertEquals("输入内容自动搜索", input.hint)
        assertEquals(InputType.TYPE_CLASS_TEXT, input.inputType and InputType.TYPE_MASK_CLASS)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, input.imeOptions and EditorInfo.IME_MASK_ACTION)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO, input.importantForAutofill)
    }

    @Test fun bothCardBindingsPreserveSpacingBackgroundAndModelText() {
        val list = RecyclerView(activity)
        list.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(activity)
        val model = GameModel.Data(name = "fixture")
        val game = ItemGameBinding.inflate(inflater, list, false).apply { m = model }
        val pull = ItemPullListBinding.inflate(inflater, list, false).apply { m = model }
        for (binding in listOf(game, pull)) {
            binding.executePendingBindings()
            val item = binding.root as FrameLayout
            val params = item.layoutParams as RecyclerView.LayoutParams
            val density = activity.resources.displayMetrics.density
            assertEquals(R.id.item, item.id)
            assertEquals((100 * density).toInt(), params.height)
            assertEquals((16 * density).toInt(), params.leftMargin)
            assertEquals(params.leftMargin, params.bottomMargin)
            assertNotNull(item.background)
            assertNotNull(item.foreground)
            assertEquals(model.name, (item.getChildAt(0) as TextView).text)
        }
    }
}
