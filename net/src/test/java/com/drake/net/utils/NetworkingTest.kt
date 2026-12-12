package com.drake.net.utils

import android.Manifest
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager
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
    @Config(sdk = [21, 29], shadows = [PermissionCheckingConnectivityManager::class])
    fun missingPermissionIsNotReportedAsOffline() {
        assertTrue(app.isNetworking())
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_NETWORK_STATE)
        val error = assertThrows(SecurityException::class.java) { app.isNetworking() }
        assertTrue(Manifest.permission.ACCESS_NETWORK_STATE in error.message.orEmpty())
    }

    // Robolectric 4.10 的 ConnectivityManager 預設不會檢查呼叫方權限。
    @Implements(ConnectivityManager::class)
    class PermissionCheckingConnectivityManager : ShadowConnectivityManager() {
        private fun enforceAccess() {
            val permission = Manifest.permission.ACCESS_NETWORK_STATE
            RuntimeEnvironment.getApplication().enforceCallingOrSelfPermission(permission, permission)
        }

        @Implementation(minSdk = 23)
        override fun getActiveNetwork(): Network? {
            enforceAccess()
            return super.getActiveNetwork()
        }

        @Implementation(maxSdk = 22)
        @Suppress("DEPRECATION") // 配合 API 21–22 的 NetworkInfo。
        override fun getActiveNetworkInfo(): android.net.NetworkInfo? {
            enforceAccess()
            return super.getActiveNetworkInfo()
        }
    }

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
