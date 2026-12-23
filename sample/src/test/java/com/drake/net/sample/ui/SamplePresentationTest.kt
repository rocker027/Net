package com.drake.net.sample.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.view.GravityCompat
import androidx.core.view.descendants
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import com.drake.brv.BindingAdapter
import com.drake.brv.utils.models
import com.drake.net.sample.R
import com.drake.net.sample.base.initializeSampleViews
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.ui.activity.MainActivity
import com.drake.net.sample.ui.fragment.EditDebounceFragment
import com.drake.net.sample.ui.fragment.SimpleRequestFragment
import com.google.android.material.textfield.TextInputLayout
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33], application = Application::class, qualifiers = "zh-rCN-w320dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SamplePresentationTest {
    @Test fun dayPaletteKeepsReadableLabels() = assertContrast(Configuration.UI_MODE_NIGHT_NO)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h540dp-night-xhdpi")
    fun nightPaletteKeepsReadableLabels() = assertContrast(Configuration.UI_MODE_NIGHT_YES)

    private fun assertContrast(mode: Int) {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(mode, app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        fun check(text: Int, background: Int, minimum: Double = 4.5) {
            val ratio = ColorUtils.calculateContrast(
                ContextCompat.getColor(app, text), ContextCompat.getColor(app, background)
            )
            val label = app.resources.getResourceEntryName(text) + " / " + app.resources.getResourceEntryName(background)
            assertTrue("$label $ratio", ratio >= minimum)
        }
        for (background in listOf(R.color.surface, R.color.background)) {
            check(R.color.onSurface, background)
            check(R.color.colorPrimary, background)
            check(R.color.textSecond, background)
            check(R.color.errorText, background)
            check(R.color.stroke, background, 3.0)
        }
        check(R.color.onPrimary, R.color.colorPrimary)
        check(R.color.consoleLabel, R.color.consoleSurface)
        check(R.color.consoleText, R.color.consoleSurface)
    }

    @Test fun daySearchFieldsUseReadableHintsAndOutlines() = checkSearchFields(false)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h540dp-night-xhdpi")
    fun nightSearchFieldsUseReadableHintsAndOutlines() = checkSearchFields(true)

    private fun checkSearchFields(dark: Boolean) {
        val host = Robolectric.buildActivity(MainActivity::class.java)
        try {
            val activity = host.get()
            activity.setTheme(R.style.AppTheme)
            if (dark) activity.delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
            host.setup()
            val drawer = activity.findViewById<DrawerLayout>(R.id.drawer)
            drawer.openDrawer(GravityCompat.START, false)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
            val page = activity.layoutInflater.inflate(R.layout.fragment_edit_debounce, FrameLayout(activity), false)
            for (root in listOf(drawer, page as ViewGroup)) {
                val density = root.resources.displayMetrics.density
                root.measure(
                    View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((540 * density).toInt(), View.MeasureSpec.EXACTLY)
                )
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                val field = root.descendants.filterIsInstance<TextInputLayout>().single()
                val bounds = Rect(0, 0, field.width, field.height)
                root.offsetDescendantRectToMyCoords(field, bounds)
                val pixels = createBitmap(root.width, root.height)
                try {
                    val canvas = Canvas(pixels)
                    canvas.drawColor(ContextCompat.getColor(activity, R.color.background))
                    root.draw(canvas)
                    // 读取实际底色和文字笔画，避开首尾图标以及文字边缘的抗锯齿像素。
                    val back = pixels[bounds.right - (32 * density).toInt(), bounds.centerY()]
                    val label = field.editText?.hint.toString()
                    val hint = (bounds.left + (60 * density).toInt() until bounds.centerX()).maxOf { x ->
                        (bounds.centerY() - 6..bounds.centerY() + 6).maxOf { y ->
                            ColorUtils.calculateContrast(pixels[x, y], back)
                        }
                    }
                    val stroke = (bounds.top..bounds.top + bounds.height() / 4).maxOf { y ->
                        ColorUtils.calculateContrast(pixels[bounds.centerX(), y], back)
                    }
                    assertTrue("$label hint=$hint stroke=$stroke dark=$dark", hint >= 4.5 && stroke >= 3.0)
                } finally {
                    pixels.recycle()
                }
            }
        } finally {
            host.pause().stop().destroy()
        }
    }

    @Test fun theLongestMethodAndItsEndpointStayLegibleAtDoubleFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        val host = Robolectric.buildActivity(FragmentActivity::class.java)
        try {
            val activity = host.get()
            activity.setTheme(R.style.AppTheme)
            host.setup()
            val fragment = SimpleRequestFragment()
            activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
            val root = fragment.requireView()
            val density = root.resources.displayMetrics.density
            val picker = root.findViewById<Spinner>(R.id.methodPicker)
            picker.setSelection((0 until picker.count).first { picker.getItemAtPosition(it) == "OPTIONS" })
            root.measure(
                View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((420 * density).toInt(), View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val method = picker.selectedView as TextView
            assertEquals("OPTIONS", method.text.toString())
            assertEquals(1, method.lineCount)
            val path = root.findViewById<TextView>(R.id.endpoint)
            assertEquals("/text", path.text.toString())
            assertEquals(1, path.lineCount)
            assertTrue(path.width > 0)
            assertEquals(0, path.layout.getEllipsisCount(0))
        } finally {
            host.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test fun aLongGameNameCanGrowBeyondTheStandardCardAtDoubleFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        val host = Robolectric.buildActivity(FragmentActivity::class.java)
        try {
            val activity = host.get()
            activity.setTheme(R.style.AppTheme)
            host.setup()
            initializeSampleViews()
            val fragment = EditDebounceFragment()
            activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
            val list = fragment.requireView().findViewById<RecyclerView>(R.id.rv)
            val name = "The Great Ace Attorney Chronicles"
            list.models = listOf(GameModel.Data(name = name))
            val adapter = list.adapter as BindingAdapter
            val holder = adapter.createViewHolder(list, adapter.getItemViewType(0))
            adapter.bindViewHolder(holder, 0)
            val card = holder.itemView as FrameLayout
            val label = card.getChildAt(0) as TextView
            val density = card.resources.displayMetrics.density
            val height = card.layoutParams.height
            card.measure(
                View.MeasureSpec.makeMeasureSpec((288 * density).toInt(), View.MeasureSpec.EXACTLY),
                if (height > 0) View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            card.layout(0, 0, card.measuredWidth, card.measuredHeight)
            assertEquals(name, label.text.toString())
            assertTrue("text=" + label.layout.height + " card=" + card.height, label.layout.height <= card.height)
        } finally {
            host.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test fun actionsWrapAndStayTappableWithDoubleSizeTextOnANarrowScreen() {
        RuntimeEnvironment.setFontScale(2f)
        val host = Robolectric.buildActivity(FragmentActivity::class.java)
        try {
            val activity = host.get()
            activity.setTheme(R.style.AppTheme)
            host.setup()
            val density = activity.resources.displayMetrics.density
            val frame = FrameLayout(activity)
            activity.setContentView(frame)
            val layouts = listOf(
                R.layout.fragment_simple_request, R.layout.fragment_upload_file, R.layout.fragment_download_file,
                R.layout.fragment_modern_data_binding, R.layout.fragment_modern_view_binding,
                R.layout.fragment_timing_request, R.layout.fragment_super_interval, R.layout.fragment_https_certificate,
                R.layout.fragment_limited_time, R.layout.fragment_unique_request, R.layout.fragment_view_model_request,
                R.layout.layout_empty, R.layout.layout_error
            )
            for (layout in layouts) {
                val root = activity.layoutInflater.inflate(layout, frame, false)
                frame.addView(root)
                frame.measure(
                    View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((420 * density).toInt(), View.MeasureSpec.EXACTLY)
                )
                frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
                val buttons = frame.descendants.filterIsInstance<Button>().filter { it.visibility == View.VISIBLE }.toList()
                assertTrue(activity.resources.getResourceEntryName(layout), buttons.isNotEmpty())
                for (button in buttons) {
                    val name = button.text.toString()
                    assertTrue(name, button.width >= 48 * density && button.height >= 48 * density)
                    assertTrue(name, button.width <= frame.width)
                    assertEquals(name, 0, button.layout.getEllipsisCount(button.lineCount - 1))
                    assertEquals(name, name.length, button.layout.getLineEnd(button.lineCount - 1))
                    assertTrue(name, button.layout.height <= button.height - button.compoundPaddingTop - button.compoundPaddingBottom)
                }
                frame.removeAllViews()
            }
        } finally {
            host.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }
}
