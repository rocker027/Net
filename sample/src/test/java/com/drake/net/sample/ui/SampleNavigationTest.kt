package com.drake.net.sample.ui

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.NavHostFragment
import com.drake.net.NetConfig
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.sample.R
import com.drake.net.sample.base.initializeSampleViews
import com.drake.net.sample.constants.Api
import com.drake.net.sample.converter.SerializationConverter
import com.drake.net.sample.mock.demoResponse
import com.drake.net.sample.ui.activity.MainActivity
import com.google.android.material.navigation.NavigationView
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28, 33], application = Application::class)
class SampleNavigationTest {
    @Test fun eachDrawerActionReachesItsScreenWithAnIsolatedClient() {
        val host = Robolectric.buildActivity(MainActivity::class.java)
        val activity = host.get()
        val app = activity.application
        val main = shadowOf(Looper.getMainLooper())
        val oldHost = NetConfig.host
        val oldClient = NetConfig.okHttpClient
        val oldConverter = NetConfig.converter
        try {
            initializeSampleViews()
            NetConfig.app = app
            NetConfig.host = Api.HOST
            NetConfig.converter = SerializationConverter()
            NetConfig.okHttpClient = OkHttpClient.Builder().toNetOkhttp()
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String): List<java.net.InetAddress> = error("Unexpected network access")
                })
                .addInterceptor { chain ->
                    val request = chain.request()
                    val reply = app.demoResponse(request.url, request.method)
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                        .code(reply.status).message("fixture").body(reply.text.toResponseBody()).build()
                }.build()
            activity.setTheme(R.style.AppTheme)
            host.setup()
            main.idle()
            val drawer = activity.findViewById<NavigationView>(R.id.drawerNav)
            val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
            val navHost = activity.supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment
            val nav = navHost.navController
            fun checkInitialized() {
                ShadowLog.getLogsForTag("Engine").firstOrNull { it.msg == "Initializing failure" }?.let {
                    throw AssertionError("Engine failed to bind the screen", it.throwable)
                }
            }
            checkInitialized()
            assertEquals(activity.getString(R.string.menu_simple_request), toolbar.title.toString())
            val entries = drawer.menu.children.toList()
            assertEquals(30, entries.size)
            for (entry in entries) {
                val label = entry.title.toString()
                assertTrue(label, drawer.menu.performIdentifierAction(entry.itemId, 0))
                main.idleFor(Duration.ofMillis(350))
                checkInitialized()
                val destination = nav.currentDestination as FragmentNavigator.Destination
                val expected = if (entry.itemId == R.id.nav_converter) R.id.serializationConvertFragment else entry.itemId
                assertEquals(label, expected, destination.id)
                val fragment = requireNotNull(navHost.childFragmentManager.primaryNavigationFragment)
                assertEquals(label, destination.className, fragment.javaClass.name)
                assertEquals(label, destination.label.toString(), toolbar.title.toString())
                assertEquals(label, destination.className.substringAfterLast('.'), toolbar.subtitle.toString())
                assertTrue(label, fragment.requireView().isAttachedToWindow)
            }
            drawer.getHeaderView(0).findViewById<android.view.View>(R.id.documentation).performClick()
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("https://liangjingkanji.github.io/Net/", intent.dataString)
        } finally {
            host.pause().stop().destroy()
            main.idle()
            NetConfig.okHttpClient.connectionPool.evictAll()
            NetConfig.host = oldHost
            NetConfig.okHttpClient = oldClient
            NetConfig.converter = oldConverter
        }
    }
}
