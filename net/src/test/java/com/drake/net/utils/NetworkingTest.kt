package com.drake.net.utils

import android.Manifest
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class NetworkingTest {
    private val app = RuntimeEnvironment.getApplication().apply {
        shadowOf(this).grantPermissions(Manifest.permission.ACCESS_NETWORK_STATE)
    }
    private val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Test
    @Config(sdk = [21])
    @Suppress("DEPRECATION") // API 21 的預設網路只能透過 NetworkInfo 觀察。
    fun legacyPathRequiresAnActiveConnectedNetwork() {
        val networks = shadowOf(manager)
        networks.setActiveNetworkInfo(null)
        assertFalse(app.isNetworking())
        networks.setActiveNetworkInfo(ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.DISCONNECTED, ConnectivityManager.TYPE_WIFI,
            0, true, android.net.NetworkInfo.State.DISCONNECTED
        ))
        assertFalse(app.isNetworking())
        networks.setActiveNetworkInfo(ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI,
            0, true, android.net.NetworkInfo.State.CONNECTED
        ))
        assertTrue(app.isNetworking())
    }

    @Test fun capabilitiesOfTheActiveNetworkDetermineConnectivity() {
        val active = requireNotNull(manager.activeNetwork)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(manager).setNetworkCapabilities(active, capabilities)
        assertFalse(app.isNetworking())
        shadowOf(capabilities).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        assertTrue(app.isNetworking())
        shadowOf(manager).setDefaultNetworkActive(false)
        assertFalse(app.isNetworking())
    }
}
